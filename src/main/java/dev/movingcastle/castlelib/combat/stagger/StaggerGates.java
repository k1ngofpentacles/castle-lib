package dev.movingcastle.castlelib.combat.stagger;

import java.lang.ref.WeakReference;

import javax.annotation.Nullable;

import com.leclowndu93150.thaumaturge.api.casters.FocusCaster;
import com.leclowndu93150.thaumaturge.api.spell.CastStyle;
import com.leclowndu93150.thaumaturge.api.spell.event.SpellCastEvent;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.combat.CombatHooks;
import dev.movingcastle.castlelib.combat.poise.Poise;
import dev.movingcastle.castlelib.combat.poise.PoiseData;
import dev.movingcastle.castlelib.combat.poise.StaggerEvent;
import dev.movingcastle.castlelib.combat.window.CombatWindows;
import dev.movingcastle.castlelib.combat.window.PerfectBlock;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * What a staggered entity may do (stagger council C-4, docs/scouting/castle-research/council/st-result.md; user answers
 * 2026-12-01: S-1 pearls allowed with spread, S-3 fizzle 25 % with a cue, S-2 grace provisional, S-4..S-7 first option).
 * Players and mobs alike, through the same events; every rule is a switch in the {@code stagger} block of the poise data
 * ({@link PoiseData.StaggerRules}). Nothing ticks: costs are taken at stagger start ({@link StaggerEvent}) or at the
 * action.
 * <p>
 * Sides: the server decides from {@link Poise}; a staggered player's own client keeps one {@code long} (the
 * {@code castlelib:stagger} payload) and runs the same use-start checks, so a refused draw shows no phantom animation
 * (council: {@code LivingEntity.startUsingItem} returns before setting {@code useItem} on cancel). Mobs need no sync.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class StaggerGates {
    /** Items whose use in progress is dropped at stagger start and whose new use is refused (beside BOW/CROSSBOW/SPEAR). */
    public static final TagKey<Item> DROP_USE = tag("stagger/drop_use");
    /** Items that cannot be used at all while staggered (shipped empty: S-1 lets ender pearls through). */
    public static final TagKey<Item> BLOCKED_ITEMS = tag("stagger/blocked_items");
    /** Items whose use while staggered fizzles with the fizzle chance: no effect, the item spent (shipped empty). */
    public static final TagKey<Item> COSTLY_ITEMS = tag("stagger/costly_items");

    /** Test hook: a fixed random source, or null for the entity's own. */
    @Nullable
    private static volatile RandomSource testRandom;

    // client side: the local player's stagger (one long, from the castlelib:stagger payload)
    private static volatile int clientEntityId = -1;
    private static volatile long clientUntil = Long.MIN_VALUE;
    private static volatile WeakReference<Level> clientLevel = new WeakReference<>(null);
    // client side: the local player's hitstun end (castlelib:hitstun)
    private static volatile long clientStunUntil = Long.MIN_VALUE;

    private StaggerGates() {
    }

    private static TagKey<Item> tag(String path) {
        return TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, path));
    }

    // ------------------------------------------------------------------ public API

    /** True while the entity is staggered: the server's poise entry, or on a client the synced bit of the local player. */
    public static boolean isStaggered(LivingEntity entity) {
        if (entity.level().isClientSide()) {
            return entity.getId() == clientEntityId && entity.level() == clientLevel.get()
                    && entity.level().getGameTime() < clientUntil;
        }
        return Poise.isStaggered(entity);
    }

    /** The first game tick the entity is no longer staggered, or {@link Long#MIN_VALUE} when it is not staggered. */
    public static long staggeredUntil(LivingEntity entity) {
        if (entity.level().isClientSide()) {
            return isStaggered(entity) ? clientUntil : Long.MIN_VALUE;
        }
        return Poise.staggeredUntil(entity);
    }

    /** True while the entity is in hitstun: the server's poise entry, or on a client the synced tick of the local player. */
    public static boolean isStunned(LivingEntity entity) {
        return stunnedUntil(entity) != Long.MIN_VALUE;
    }

    /** The first game tick the entity is no longer in hitstun, or {@link Long#MIN_VALUE} when it is not stunned. */
    public static long stunnedUntil(LivingEntity entity) {
        if (entity.level().isClientSide()) {
            return entity.getId() == clientEntityId && entity.level() == clientLevel.get()
                    && entity.level().getGameTime() < clientStunUntil ? clientStunUntil : Long.MIN_VALUE;
        }
        return Poise.stunnedUntil(entity);
    }

    /** Stunned or staggered: the one check for "may not start a melee, a dodge or a new use" (hitstun council). */
    public static boolean isLocked(LivingEntity entity) {
        return isStunned(entity) || isStaggered(entity);
    }

    /**
     * The beam stray (council: one rotation at fire): {@code look} turned by {@code stray_degrees} up, down, left or right
     * (picked at random, relative to the look) while the entity is staggered; {@code look} unchanged otherwise. Spells
     * that aim once at fire (Concilium's Shadowbeam) call this on the vector they aim along.
     */
    public static Vec3 strayLook(LivingEntity entity, Vec3 look) {
        PoiseData.StaggerRules rules = PoiseData.staggerRules();
        if (!rules.strayEnabled() || rules.strayDegrees() == 0.0 || look.lengthSqr() < 1.0E-12 || !isStaggered(entity)) {
            return look;
        }
        Vec3 dir = look.normalize();
        Vec3 right = dir.cross(new Vec3(0.0, 1.0, 0.0));
        if (right.lengthSqr() < 1.0E-8) {
            right = new Vec3(1.0, 0.0, 0.0); // looking straight up or down
        }
        right = right.normalize();
        Vec3 up = right.cross(dir).normalize();
        int pick = random(entity).nextInt(4);
        // rotating about an axis perpendicular to the look turns it by exactly the angle
        Vec3 axis = pick < 2 ? up : right;
        double angle = Math.toRadians(rules.strayDegrees()) * ((pick & 1) == 0 ? 1.0 : -1.0);
        return rotate(look, axis, angle);
    }

    /** Test hook: fixes the random source of every stagger roll (fizzle, stray, spread); null restores the entity's own. */
    public static void setRandom(@Nullable RandomSource random) {
        testRandom = random;
    }

    // ------------------------------------------------------------------ internals

    static RandomSource random(LivingEntity entity) {
        RandomSource r = testRandom;
        return r != null ? r : entity.getRandom();
    }

    /** Payload handler (client): the local player is staggered until {@code until}. */
    /**
     * The dodge's accept stops an item use in progress (USER card 2026-12-11 "Dodge interrupts it"): vanilla's {@code LivingEntity.stopUsingItem}
     * (the item's {@code onStopUsing}, the use flag cleared, the use item emptied) and NEVER {@code releaseUsingItem}: no {@code releaseUsing} (no arrow, no
     * cast), no {@code finishUsingItem} (no food eaten), no {@code LivingEntityUseItemEvent.Stop}. Server: a channelled cast's beam is told to stop (as its
     * stagger path does); the use flag syncs to every client. Client (the owner, at the press): the local use ends at once. Nothing happens when no use runs.
     */
    public static void dropUse(Player player) {
        if (!player.isUsingItem()) {
            return;
        }
        ItemStack using = player.getUseItem();
        InteractionHand hand = player.getUsedItemHand();
        player.stopUsingItem();
        if (!player.level().isClientSide() && using.getItem() instanceof FocusCaster caster) {
            WandStagger.beamStopIfChanneled(player, using, caster, hand);
        }
    }

    static void setClientStagger(Player player, long until) {
        if (player.getId() != clientEntityId || player.level() != clientLevel.get()) {
            clientStunUntil = Long.MIN_VALUE;
        }
        clientLevel = new WeakReference<>(player.level());
        clientEntityId = player.getId();
        clientUntil = until;
    }

    /** Payload handler (client): the hitstun end ({@link Long#MIN_VALUE} = unchanged). */
    static void setClientHitstun(Player player, long stunUntil) {
        if (player.getId() != clientEntityId || player.level() != clientLevel.get()) {
            clientUntil = Long.MIN_VALUE; // a new player or level: the old stagger bit belongs to someone else
        }
        clientLevel = new WeakReference<>(player.level());
        clientEntityId = player.getId();
        if (stunUntil != Long.MIN_VALUE) {
            clientStunUntil = stunUntil;
        }
    }

    /** Rodrigues rotation of {@code v} about the unit {@code axis}. */
    static Vec3 rotate(Vec3 v, Vec3 axis, double angle) {
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        Vec3 cross = axis.cross(v);
        double dot = axis.dot(v);
        return v.scale(cos).add(cross.scale(sin)).add(axis.scale(dot * (1.0 - cos)));
    }

    /** {@code v} turned by a random angle up to {@code maxDegrees} in a random direction around it. */
    static Vec3 spread(Vec3 v, double maxDegrees, RandomSource random) {
        double len = v.length();
        if (len < 1.0E-9 || maxDegrees <= 0.0) {
            return v;
        }
        double angle = Math.toRadians(maxDegrees) * random.nextDouble();
        double roll = Mth.TWO_PI * random.nextDouble();
        Vec3 dir = v.scale(1.0 / len);
        Vec3 a = Math.abs(dir.y) < 0.99 ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
        Vec3 p1 = dir.cross(a).normalize();
        Vec3 p2 = dir.cross(p1).normalize();
        Vec3 axis = p1.scale(Math.cos(roll)).add(p2.scale(Math.sin(roll)));
        return rotate(v, axis, angle);
    }

    /** A draw: use animation BOW, CROSSBOW or SPEAR, or the tag {@code drop_use}; never a Thaumaturge caster (wands use BOW). */
    static boolean isDraw(ItemStack stack) {
        if (stack.isEmpty() || stack.getItem() instanceof FocusCaster) {
            return false;
        }
        if (stack.is(DROP_USE)) {
            return true;
        }
        UseAnim anim = stack.getUseAnimation();
        return anim == UseAnim.BOW || anim == UseAnim.CROSSBOW || anim == UseAnim.SPEAR;
    }

    /** A shield raise (use animation BLOCK): allowed in hitstun. */
    static boolean isShield(ItemStack stack) {
        return !stack.isEmpty() && stack.getUseAnimation() == UseAnim.BLOCK;
    }

    private static boolean chargedCaster(ItemStack stack) {
        return stack.getItem() instanceof FocusCaster caster && WandStagger.style(caster, stack) == CastStyle.CHARGED;
    }

    private static void fizzleCue(LivingEntity caster, InteractionHand hand) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster, new StaggerNetwork.FizzlePayload(caster.getId(), hand));
    }

    // ------------------------------------------------------------------ events

    /** Stagger start: perfect block closed, the player told, a draw dropped, a charge reset, a channel's burst taken. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onStagger(StaggerEvent event) {
        LivingEntity target = event.getTarget();
        if (target.level().isClientSide()) {
            return;
        }
        PoiseData.StaggerRules rules = PoiseData.staggerRules();
        if (rules.closePerfectBlock()) {
            CombatWindows.close(target, PerfectBlock.KIND);
        }
        if (target instanceof ServerPlayer player && player.connection != null) {
            PacketDistributor.sendToPlayer(player, new StaggerNetwork.StaggerPayload(target.level().getGameTime() + event.getTicks()));
        }
        if (!target.isUsingItem()) {
            return;
        }
        ItemStack using = target.getUseItem();
        if (using.getItem() instanceof FocusCaster caster) {
            WandStagger.onStagger(target, using, caster, rules);
        } else if (rules.dropDraw() && isDraw(using)) {
            target.stopUsingItem(); // never releaseUsingItem: no shot, ammo kept; the use flag syncs to every client
        }
    }

    /** Use start (both sides, players and mobs): new draws and charged casts refused, eating and drinking slowed. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onUseStart(LivingEntityUseItemEvent.Start event) {
        LivingEntity entity = event.getEntity();
        ItemStack stack = event.getItem();
        if (isStunned(entity) && !isShield(stack)) {
            event.setCanceled(true); // hitstun: no new use; a plain shield block holds
            return;
        }
        if (!isStaggered(entity)) {
            return;
        }
        PoiseData.StaggerRules rules = PoiseData.staggerRules();
        if (rules.blockedItemsEnabled() && stack.is(BLOCKED_ITEMS)) {
            event.setCanceled(true);
            return;
        }
        if (stack.getItem() instanceof FocusCaster) {
            if (rules.cancelCharged() && chargedCaster(stack)) {
                event.setCanceled(true);
            }
            return;
        }
        if (rules.blockNewDraw() && isDraw(stack)) {
            event.setCanceled(true);
            // lq-377: the hand is the one holding this stack (the use has not set its hand yet); main when neither is
            InteractionHand hand = entity.getMainHandItem() != stack && entity.getOffhandItem() == stack ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
            dev.movingcastle.castlelib.anim.AnimSignalWiring.staggeredDrawRefused(entity, hand, staggeredUntil(entity));
            return;
        }
        UseAnim anim = stack.getUseAnimation();
        if (rules.eatDrinkEnabled() && (anim == UseAnim.EAT || anim == UseAnim.DRINK) && event.getDuration() > 0) {
            event.setDuration(event.getDuration() + rules.eatDrinkExtraTicks());
        }
    }

    /**
     * Right-click with an item (both sides, players): refused before {@code Item.use} runs for blocked items, draws and
     * charged casts, so the client never starts a phantom use; a loaded crossbow's shot is not a draw and passes.
     * Costly items roll the fizzle on the server.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        Player player = event.getEntity();
        ItemStack stack = event.getItemStack();
        if (isStunned(player) && !isShield(stack)) {
            event.setCanceled(true); // hitstun: no new use (both sides: the client reads the synced tick)
            return;
        }
        if (!isStaggered(player)) {
            return;
        }
        PoiseData.StaggerRules rules = PoiseData.staggerRules();
        if (rules.blockedItemsEnabled() && stack.is(BLOCKED_ITEMS)) {
            event.setCanceled(true);
            return;
        }
        if (stack.getItem() instanceof FocusCaster) {
            if (rules.cancelCharged() && chargedCaster(stack)) {
                event.setCanceled(true);
            }
            return;
        }
        if (rules.blockNewDraw() && isDraw(stack) && !CrossbowItem.isCharged(stack)) {
            event.setCanceled(true);
            dev.movingcastle.castlelib.anim.AnimSignalWiring.staggeredDrawRefused(player, event.getHand(), staggeredUntil(player)); // lq-377 (server only inside)
            return;
        }
        if (rules.costlyItemsEnabled() && rules.fizzleEnabled() && stack.is(COSTLY_ITEMS) && !player.level().isClientSide()
                && random(player).nextDouble() < rules.fizzleChance()) {
            event.setCanceled(true);
            ItemStack spent = stack.copyWithCount(1);
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            NeoForge.EVENT_BUS.post(new FizzleEvent(player, null, spent, event.getHand()));
            fizzleCue(player, event.getHand());
        }
    }

    /**
     * Throwables (snowball, egg, potion, ender pearl: S-1) thrown by a staggered entity spread by up to the angle; a
     * loaded crossbow's shot (S-8: allowed, inaccurate) spreads by {@link CombatHooks#staggeredRangedSpread}. Vanilla
     * aims each projectile before {@code addFreshEntity} (ProjectileWeaponItem.shoot), so every multishot projectile
     * joins on its own and takes its own roll.
     */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() || event.getLevel().isClientSide()
                || !(event.getEntity() instanceof Projectile projectile)
                || !(projectile.getOwner() instanceof LivingEntity owner)) {
            return;
        }
        PoiseData.StaggerRules rules = PoiseData.staggerRules();
        double degrees;
        if (projectile instanceof ThrowableItemProjectile) {
            if (!rules.throwSpreadEnabled() || !isStaggered(owner)) {
                return;
            }
            degrees = rules.throwSpreadDegrees();
        } else if (isCrossbowShot(projectile, owner)) {
            if (!rules.staggeredRangedSpreadEnabled() || !isStaggered(owner)) {
                return;
            }
            degrees = CombatHooks.staggeredRangedSpread(owner, rules.staggeredRangedSpread());
        } else {
            return;
        }
        projectile.setDeltaMovement(spread(projectile.getDeltaMovement(), degrees, random(owner)));
        dev.movingcastle.castlelib.anim.AnimSignalWiring.staggeredSpread(owner, projectile, !(projectile instanceof ThrowableItemProjectile));
    }

    /**
     * A crossbow's shot. Arrows carry their weapon ({@code AbstractArrow.getWeaponItem()}, set in the constructor from
     * {@code CrossbowItem.createProjectile}); any {@link CrossbowItem} counts, not only {@code Items.CROSSBOW}. A
     * firework carries no weapon, only {@code shotAtAngle} (true from the crossbow and from dispensers, which set no
     * owner), so it counts when shot at an angle by a living owner holding a crossbow in either hand (the charged
     * projectiles are already emptied by then: CrossbowItem.performShooting).
     */
    static boolean isCrossbowShot(Projectile projectile, LivingEntity owner) {
        if (projectile instanceof AbstractArrow arrow) {
            ItemStack weapon = arrow.getWeaponItem();
            return weapon != null && weapon.getItem() instanceof CrossbowItem;
        }
        if (projectile instanceof FireworkRocketEntity firework) {
            return firework.isShotAtAngle() && (owner.getMainHandItem().getItem() instanceof CrossbowItem
                    || owner.getOffhandItem().getItem() instanceof CrossbowItem);
        }
        return false;
    }

    /**
     * The spell cast gate (players and mobs: the host posts {@code SpellCastEvent.Pre} for wand casts at
     * content/spell/casting/SpellCasting.java:115 and mob casts at content/spell/engine/SpellBindings.java:50). Lowest
     * priority, so a cast another listener refused is never charged. INSTANT: fizzles with {@code fizzle_chance}: the
     * wand pays what the host would have paid, then the event is cancelled (a cancel alone pays nothing, and
     * {@code setPower(0)} still runs the spell's nodes: SpellEngine.java:60-75). CHARGED: cancelled. CHANNELED: allowed.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onSpellPre(SpellCastEvent.Pre event) {
        LivingEntity caster = event.caster();
        if (caster.level().isClientSide() || !isStaggered(caster)) {
            return;
        }
        PoiseData.StaggerRules rules = PoiseData.staggerRules();
        CastStyle style = event.style();
        if (style == CastStyle.CHARGED) {
            if (rules.cancelCharged()) {
                event.setCanceled(true);
            }
            return;
        }
        if (style != CastStyle.INSTANT || !rules.fizzleEnabled() || !(random(caster).nextDouble() < rules.fizzleChance())) {
            return;
        }
        InteractionHand hand = null;
        if (caster instanceof Player player) {
            hand = WandStagger.payFizzle(player, event.focus(), event.spell(), event.visCost());
        }
        if (hand == null) {
            hand = InteractionHand.MAIN_HAND;
        }
        event.setCanceled(true);
        NeoForge.EVENT_BUS.post(new FizzleEvent(caster, event.spell(), event.focus(), hand));
        fizzleCue(caster, hand);
    }
}
