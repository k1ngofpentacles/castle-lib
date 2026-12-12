package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.rig.OwnHandSplit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import dev.movingcastle.castlelib.mixin.client.rig.ItemInHandRendererAccessor;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.UseAnim;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderHandEvent;

/**
 * One-pass own body, part 2 (brief castle-lib-one-pass, PROVISIONAL(one-pass-own-body)): the hands the hand pass keeps. Rules and the pure half:
 * {@link OwnHandSplit}. Per frame, in {@link OwnBodyDraw#prePose} (before the world pass draws the body), {@link #compute} decides which hands are
 * VANILLA: the map, eating and drinking and the spyglass in use (USER card 2026-12-11), and every hand a mod takes over. For a vanilla hand the body hides
 * the arm ({@link #hideArms}, also on the armour's arm) and the held item ({@code ItemInHandLayerRigMixin}); the hand pass is NOT cancelled for it
 * ({@code ItemInHandRendererHandMixin}), so vanilla's screen hand or the mod's own renderer draws it.
 *
 * <p>Takeover detection, part 4 item 7 (the one-frame double arm): the takeover is DECIDED BEFORE the body draws, from the held item and the takeover mods' own
 * conditions ({@link OwnHandSplit.Kind}: Thaumaturge's wand (any {@code ItemWand}, Thaumic Bases' casting bracelet included) and thaumometer, Concilium's
 * Astral Monitor and drum), each with the hands it draws ({@link OwnHandSplit#takeover}): the wand draws its own hand only, the thaumometer, the monitor
 * and the drum both arms from the main hand's event with the off hand empty. This was chosen over drawing the hand pass first (the world pass must come
 * first: depth, fog, Iris) and over posting a trial {@code RenderHandEvent} (the mods draw and advance their state in the handler): it reads item classes
 * and two live stacks, changes no draw order and posts no event. The memory stays as the fallback for every other mod and for takeovers that depend on
 * the mod's own state (a mill grinding, a bracelet's cast): a LOWEST-priority, {@code receiveCanceled} listener on {@code RenderHandEvent} sees the final state
 * ({@code isCanceled}) whatever the mod's priority; keyed by the item in the hand so a switch of item is right at once; an unknown mod is assumed
 * one-handed. The one frame left: the first frame of an UNKNOWN or state-dependent takeover still shows both arms. A hand pass call that reaches vanilla
 * (nobody cancelled) always draws the hand for a hand the memory still holds, so there is never a frame with no arm. Idle cost: two class lookups
 * (cached per item class) and two set lookups per frame, two hash adds per hand pass.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class OwnBodyHands {
    private static final boolean[] VANILLA = new boolean[2];
    private static final OwnHandSplit.Memory<Item> TAKEN = new OwnHandSplit.Memory<>();

    private OwnBodyHands() {
    }

    /** Sees the final state of every hand's event, after every other listener. */
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onRenderHand(RenderHandEvent event) {
        TAKEN.record(event.getHand() == InteractionHand.MAIN_HAND ? 0 : 1, event.getItemStack().getItem(), event.isCanceled());
    }

    /** Called once per frame by {@link OwnBodyDraw#prePose} when the own body is wanted. */
    static void compute(LocalPlayer player) {
        // part 2b item 2: the renderer's CACHED stacks (what the hand pass, RenderHandEvent and the takeover mods draw; they lag a swap by about 3 ticks)
        ItemInHandRendererAccessor cache = (ItemInHandRendererAccessor) Minecraft.getInstance().gameRenderer.itemInHandRenderer;
        ItemStack main = cache.castlelib$mainHandItem(), off = cache.castlelib$offHandItem();
        int using = player.isUsingItem() ? (player.getUsedItemHand() == InteractionHand.MAIN_HAND ? 0 : 1) : -1;
        UseAnim anim = using >= 0 ? player.getUseItem().getUseAnimation() : UseAnim.NONE;
        OwnHandSplit.In in = IN;
        in.mainMap = main.getItem() instanceof MapItem;
        in.offMap = off.getItem() instanceof MapItem;
        in.mainEmpty = main.isEmpty();
        in.offEmpty = off.isEmpty();
        in.using = using;
        in.eatsOrDrinks = anim == UseAnim.EAT || anim == UseAnim.DRINK;
        in.scoping = using >= 0 && player.isScoping();
        // part 4 item 7: what each hand's takeover draws THIS frame, before the body draws (known items), else last frame's event (the memory, one-handed)
        ItemStack liveMain = player.getMainHandItem(), liveOff = player.getOffhandItem();
        OwnHandSplit.Kind kMain = kindOf(main.getItem()), kOff = kindOf(off.getItem());
        boolean stance = kOff == OwnHandSplit.Kind.DRUM && (liveMain.isEmpty() || isBracelet(liveMain.getItem())); // Concilium's off-hand drum stance
        boolean playingOff = player.isUsingItem() && player.getUsedItemHand() == InteractionHand.OFF_HAND;
        in.takeMain = kMain != OwnHandSplit.Kind.NONE ? OwnHandSplit.takeover(kMain, true, liveOff.isEmpty(), false, false)
                : OwnHandSplit.fromMemory(TAKEN.taken(0, main.getItem()));
        in.takeOff = kOff != OwnHandSplit.Kind.NONE ? OwnHandSplit.takeover(kOff, false, liveMain.isEmpty(), stance, playingOff || liveMain.isEmpty())
                : OwnHandSplit.fromMemory(TAKEN.taken(1, off.getItem()));
        // item 3: vanilla's own selection of the hands it calls (the live stacks, as vanilla's evaluateWhichHandsToRender reads them)
        ItemStack lm = player.getMainHandItem(), lo = player.getOffhandItem();
        boolean bowish = lm.is(Items.BOW) || lo.is(Items.BOW) || lm.is(Items.CROSSBOW) || lo.is(Items.CROSSBOW);
        int sel = OwnHandSplit.handsRendered(bowish, player.isUsingItem(), player.isUsingItem() && (player.getUseItem().is(Items.BOW) || player.getUseItem().is(Items.CROSSBOW)),
                using, lm.is(Items.CROSSBOW) && CrossbowItem.isCharged(lm), lo.is(Items.CROSSBOW) && CrossbowItem.isCharged(lo));
        in.rendersMain = (sel & 1) != 0;
        in.rendersOff = (sel & 2) != 0;
        OwnHandSplit.decide(VANILLA, in);
    }

    static OwnHandSplit.Kind kindOf(Item item) {
        return OwnHandSplit.kindOfClass(item.getClass());
    }

    static boolean isBracelet(Item item) {
        return OwnHandSplit.isBraceletClass(item.getClass());
    }

    private static final OwnHandSplit.In IN = new OwnHandSplit.In();
    private static final boolean[] ARMS = new boolean[2];

    /** This frame's decision for {@code hand}: true = the hand pass draws it (the body hides that arm and item). */
    public static boolean vanillaHand(InteractionHand hand) {
        return VANILLA[hand == InteractionHand.MAIN_HAND ? 0 : 1];
    }

    /** True when the body (and not the hand pass) drew {@code hand} this frame: the world pass drew the body and the hand is not a vanilla one. */
    public static boolean bodyDrewHand(InteractionHand hand) {
        return OwnBodyDraw.worldDrew() && !vanillaHand(hand);
    }

    /**
     * True when {@code entity} is the local player and the world pass of this frame drew {@code hand}'s arm on the own body ({@link #bodyDrewHand}): that
     * arm's pose on the screen is the body's, so a hand pass of the same frame does not re-read it (SliceLive keeps the body's head-key rows). False with no
     * own body drawn (plain first person, a cancelled draw) and for a vanilla hand: there the hand pass draws the arm.
     */
    public static boolean bodyDrewArm(net.minecraft.world.entity.LivingEntity entity, InteractionHand hand) {
        return entity == Minecraft.getInstance().player && bodyDrewHand(hand);
    }

    /** The hand pass's gate for one hand (the mixin): cancel it when the body drew that hand. */
    public static boolean cancelsHandPass(InteractionHand hand) {
        return OwnHandSplit.cancelsHandPass(OwnBodyDraw.worldDrew(), vanillaHand(hand));
    }

    /**
     * Hides the arm of every vanilla hand on a humanoid model (the player model while the body draws, and the armour's model, whose chest piece has its own
     * arm parts). A player model also hides its sleeve. Only for the local player's world draw.
     */
    public static void hideArms(HumanoidModel<?> m) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        OwnHandSplit.armsHidden(VANILLA, p.getMainArm() == HumanoidArm.RIGHT, ARMS); // left-handers: the main hand is the left arm
        boolean right = ARMS[0], left = ARMS[1];
        if (right) m.rightArm.visible = false;
        if (left) m.leftArm.visible = false;
        if (m instanceof net.minecraft.client.model.PlayerModel<?> pm) {
            if (right) pm.rightSleeve.visible = false;
            if (left) pm.leftSleeve.visible = false;
        }
    }
}
