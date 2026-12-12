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
 * <p>Takeover detection (the report's answer): a LOWEST-priority, {@code receiveCanceled} listener on {@code RenderHandEvent} sees the final state
 * ({@code isCanceled}) whatever the mod's priority, for every mod alike, with no list to keep; it is keyed by the item in the hand so a switch of item
 * is right at once. The one frame it costs: a takeover is seen in the hand pass, after the world pass drew the body, so the first frame of a NEW item's
 * takeover shows both arms. A hand pass call that reaches vanilla (nobody cancelled) always draws the hand for a hand the memory still holds, so there is
 * never a frame with no arm. Idle cost: two set lookups per frame, two hash adds per hand pass.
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
        in.takenMain = TAKEN.taken(0, main.getItem());
        in.takenOff = TAKEN.taken(1, off.getItem());
        // item 3: vanilla's own selection of the hands it calls (the live stacks, as vanilla's evaluateWhichHandsToRender reads them)
        ItemStack lm = player.getMainHandItem(), lo = player.getOffhandItem();
        boolean bowish = lm.is(Items.BOW) || lo.is(Items.BOW) || lm.is(Items.CROSSBOW) || lo.is(Items.CROSSBOW);
        int sel = OwnHandSplit.handsRendered(bowish, player.isUsingItem(), player.isUsingItem() && (player.getUseItem().is(Items.BOW) || player.getUseItem().is(Items.CROSSBOW)),
                using, lm.is(Items.CROSSBOW) && CrossbowItem.isCharged(lm), lo.is(Items.CROSSBOW) && CrossbowItem.isCharged(lo));
        in.rendersMain = (sel & 1) != 0;
        in.rendersOff = (sel & 2) != 0;
        OwnHandSplit.decide(VANILLA, in);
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
