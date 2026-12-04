package dev.movingcastle.castlelib.combat.poise;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.api.anim.AnimSignals;
import dev.movingcastle.castlelib.combat.CombatHooks;
import dev.movingcastle.castlelib.combat.hitstun.HitTier;
import dev.movingcastle.castlelib.combat.hitstun.HitTiers;
import dev.movingcastle.castlelib.combat.hitstun.HitstunEvent;
import dev.movingcastle.castlelib.combat.hitstun.HitstunRules;
import dev.movingcastle.castlelib.combat.hitstun.StunProfile;
import dev.movingcastle.castlelib.combat.stagger.StaggerGrace;
import dev.movingcastle.castlelib.combat.stagger.StaggerNetwork;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Poise and stagger (docs/design/castle-lib-combat.md section 3). Server only. An entity's entry exists only while a fight
 * is on: it is created on the first hit taken and dropped {@link #DROP_AFTER} ticks after the last one (checked on read,
 * plus an expired-entry sweep on insert, death, logout, dimension change and server stop). Regain is computed on read,
 * never ticked. At 0 the entity is staggered: no outgoing melee for {@link #STAGGER_TICKS}, a -50 % movement-speed
 * modifier, a knockback away from the attacker, poise refilled, players' attack strength reset, {@link StaggerEvent}.
 * Staggered players keep the use key (card C-4).
 * <p>
 * The only timed work is the speed modifier's removal: a one-shot {@link StaggerClock} that is registered on the game bus
 * only while a stagger is pending and unregisters itself when the last one ends (idle cost: none).
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class Poise {
    /** Ticks after the last hit before regain starts (GUESS, card C-1). */
    public static final int REGAIN_DELAY = 40;
    /** Ticks from empty to full: regainPerTick = max / this x poiseRegainScale (GUESS, card C-1). */
    public static final double REGAIN_FULL_TICKS = 60.0;
    /** An entry is dropped this many ticks after its last hit. */
    public static final int DROP_AFTER = 200;
    /** Stagger length (GUESS, card C-1). */
    public static final int STAGGER_TICKS = 20;
    /** Stagger knockback strength, away from the attacker (GUESS, card C-1). */
    public static final double STAGGER_KNOCKBACK = 0.4;
    /** Movement-speed change while staggered, ADD_MULTIPLIED_TOTAL (GUESS, card C-1). */
    public static final double STAGGER_SPEED = -0.5;
    /** Projectile hits deal this share of the weapon's poise damage. */
    public static final double PROJECTILE_SHARE = 0.5;
    /**
     * Hits on an already staggered entity cost no poise, so a stagger cannot be chained into a lock.
     * PROVISIONAL(C-5): the spec does not say; the alternative is draining normally and re-staggering at the next 0.
     */
    public static final boolean NO_POISE_DAMAGE_WHILE_STAGGERED = true;

    /** The signal a shrug sends (registered in {@code data/castlelib/castlelib/anim_signals/braced.json}). */
    public static final ResourceLocation BRACED_SIGNAL = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "braced");

    public static final ResourceLocation STAGGER_MODIFIER = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "stagger");

    private static final class Entry {
        final double max;
        /** Poise as of {@link #lastHit}. */
        double value;
        long lastHit;
        long staggerUntil = Long.MIN_VALUE;
        /** No hitstun before this tick: the flinch-only immunity after a stagger (H-4, {@link StaggerGrace}). */
        long immuneUntil = Long.MIN_VALUE;
        /** Hitstun: the first tick the entity is no longer stunned. */
        long stunUntil = Long.MIN_VALUE;
        /** Hitstun chain step n (per victim) and the tick it resets (30 after the last hit taken, H-2). */
        int chain;
        long chainUntil = Long.MIN_VALUE;
        /** Tier of the last stun-tier hit in the chain (H-6: heavy after heavy, break after break). */
        @Nullable
        HitTier lastTier;
        /** Stagger chain step m (design 15.8) and the tick it lapses; unused for a body the chain does not apply to. */
        int staggerStep;
        long staggerChainUntil = Long.MIN_VALUE;

        Entry(double max, long now) {
            this.max = max;
            this.value = max;
            this.lastHit = now;
        }
    }

    /** Server thread only. */
    private static final Map<UUID, Entry> ENTRIES = new HashMap<>();
    private static long lastSweep = Long.MIN_VALUE;

    private Poise() {
    }

    // ------------------------------------------------------------------ public API

    /**
     * Deals {@code amount} poise damage to {@code target}; staggers it at 0. The entry point for parry and other mods. A
     * bare hit counts as weight 0 in the stagger chain ({@link #hit(LivingEntity, double, LivingEntity, HitTier)}).
     */
    public static void hit(LivingEntity target, double amount, @Nullable LivingEntity attacker) {
        hit(target, amount, attacker, null);
    }

    /**
     * Like {@link #hit(LivingEntity, double, LivingEntity)}; {@code tier} is the tier of the hit, which gives the stagger
     * chain its weight when this hit empties the poise ({@code chain_weight}; null or light or medium: 0). At 0 poise the
     * body is staggered for {@link StaggerGrace#staggerTicks(LivingEntity, int, int)} ticks, or, when the chain has run
     * out of length, shrugs it off ({@link StaggerShrugEvent}).
     */
    public static void hit(LivingEntity target, double amount, @Nullable LivingEntity attacker, @Nullable HitTier tier) {
        hit(target, amount, attacker, tier, null, 20.0);
    }

    /**
     * Like {@link #hit(LivingEntity, double, LivingEntity, HitTier)} with the weapon that lands the hit (lq-393a, design
     * combat-martial-arts 4.2): when this hit empties the poise the stagger is {@code round(stagger x keep^m)} of the
     * {@code profile} at the attacker's {@code rhythm}; a null profile is the tier path ({@code round(20 x 0.6^m)}). The tier no
     * longer gives the chain a weight.
     */
    public static void hit(LivingEntity target, double amount, @Nullable LivingEntity attacker, @Nullable HitTier tier,
                           @Nullable StunProfile profile, double rhythm) {
        if (target == null || target.level().isClientSide() || !(amount > 0.0) || !target.isAlive()) {
            return;
        }
        long now = target.level().getGameTime();
        Entry e = entry(target, now);
        if (NO_POISE_DAMAGE_WHILE_STAGGERED && now < e.staggerUntil) {
            e.lastHit = now;
            return;
        }
        e.value = valueAt(target, e, now) - amount;
        e.lastHit = now;
        if (e.value <= 0.0) {
            boolean chains = StaggerGrace.chains(target);
            int step = 0;
            if (chains) {
                if (now >= e.staggerChainUntil) {
                    e.staggerStep = 0; // the chain lapsed (checked here, nothing ticks)
                }
                step = e.staggerStep;
            }
            int ticks = StaggerGrace.staggerTicks(target, step, profile, rhythm);
            if (chains) {
                e.staggerStep = step + 1;
                e.staggerChainUntil = now + Math.max(0, ticks) + PoiseData.chainRules().reset();
            }
            if (ticks > 0) {
                stagger(target, attacker, e, now, ticks, step);
            } else {
                shrug(target, attacker, e, step, StaggerGrace.braceTicks(step, profile, rhythm));
            }
        }
    }

    /**
     * A landed hit of {@code tier}: {@code amount} poise damage ({@link #hit}), then the hitstun ({@link #stun}).
     * Returns the stun ticks set (0: braced, immune, staggered, tick tier, or break after break).
     */
    public static int landHit(LivingEntity target, double amount, @Nullable LivingEntity attacker, HitTier tier) {
        return landHit(target, amount, attacker, tier, null, 20.0);
    }

    /** {@link #landHit(LivingEntity, double, LivingEntity, HitTier)} by the weapon {@code profile} at {@code rhythm} (lq-393a). */
    public static int landHit(LivingEntity target, double amount, @Nullable LivingEntity attacker, HitTier tier,
                              @Nullable StunProfile profile, double rhythm) {
        if (target == null || target.level().isClientSide() || !target.isAlive()) {
            return 0;
        }
        hit(target, amount, attacker, tier, profile, rhythm);
        return stun(target, attacker, tier, profile, rhythm);
    }

    /**
     * Hitstun for a hit of {@code tier} (hitstun council, answers H-1..H-6): stun = round(base x stun_resist x
     * regression^n), n the victim's chain step; below {@code braced_below} the hit is braced (no stun). The chain resets
     * {@code chain_reset} ticks after the last hit taken, on stagger, on a negating dodge and on death. Heavy after heavy
     * skips {@code heavy_after_heavy_extra} steps (the chain counts n+2); break after break is poise only; the tick tier
     * never stuns and never advances n. No stun while staggered or inside the post-stagger immunity. Returns the ticks set.
     */
    public static int stun(LivingEntity target, @Nullable LivingEntity attacker, HitTier tier) {
        return stun(target, attacker, tier, null, 20.0);
    }

    /**
     * {@link #stun(LivingEntity, LivingEntity, HitTier)} by the weapon that lands the hit (lq-393a, design combat-martial-arts
     * 4.2, 4.5): stun = round(first stun x stun_resist x keep^n) with the first stun bounded by the attacker's {@code rhythm}; a
     * null profile is the tier path, round(base x stun_resist x regression^n).
     */
    public static int stun(LivingEntity target, @Nullable LivingEntity attacker, HitTier tier, @Nullable StunProfile profile,
                           double rhythm) {
        if (target == null || tier == null || target.level().isClientSide() || !target.isAlive()) {
            return 0;
        }
        HitstunRules rules = PoiseData.hitstunRules();
        if (!rules.enabled()) {
            return 0;
        }
        long now = target.level().getGameTime();
        Entry e = entry(target, now);
        e.lastHit = Math.max(e.lastHit, now);
        if (now >= e.chainUntil) {
            e.chain = 0;
            e.lastTier = null;
        }
        if (tier != HitTier.TICK) {
            // P6-T (USER 2026-12-01, decisions 6292789): only stun-capable hits refresh the chain reset; a beam alone lets it lapse.
            e.chainUntil = now + rules.chainReset();
        }
        if (tier == HitTier.TICK ||now < e.staggerUntil || now < e.immuneUntil) {
            return 0;
        }
        if (tier == HitTier.BREAK && e.lastTier == HitTier.BREAK && !rules.breakAfterBreakStuns()) {
            return 0;
        }
        int n = e.chain;
        if (tier == HitTier.HEAVY && e.lastTier == HitTier.HEAVY) {
            n += Math.max(0, rules.heavyAfterHeavyExtra());
        }
        double resist = PoiseData.resistFor(target).stunMult();
        int ticks = profile == null ? rules.stunTicks(rules.base(tier) * resist, n)
                : profile.stunTicks(PoiseData.stunRules(), rules.base(tier), resist, n, rhythm, rules.bracedBelow());
        e.chain = n + 1;
        e.lastTier = tier;
        if (ticks <= 0) {
            return 0; // braced: damage and poise landed, no stun
        }
        // lq-344 S3c (design 15.4): a hit shorter than the hold of the victim's loading strike is poised through, by the same braced path
        // (the chain above has advanced and refreshed; no stun, no HitstunEvent). Only a victim with a strike loading is asked.
        if (dev.movingcastle.castlelib.combat.strike.Strikes.poisedThrough(target, attacker, tier, ticks, n)) {
            return 0;
        }
        e.stunUntil = Math.max(e.stunUntil, now + ticks);
        NeoForge.EVENT_BUS.post(new HitstunEvent(target, attacker, tier, ticks, n));
        if (target instanceof ServerPlayer player && player.connection != null) {
            PacketDistributor.sendToPlayer(player, new StaggerNetwork.HitstunPayload(e.stunUntil, Long.MIN_VALUE));
        }
        return ticks;
    }

    /** The first tick the entity is no longer stunned, or {@link Long#MIN_VALUE} when it is not stunned. */
    public static long stunnedUntil(LivingEntity entity) {
        if (ENTRIES.isEmpty()) {
            return Long.MIN_VALUE;
        }
        long now = entity.level().getGameTime();
        Entry e = live(entity, now);
        return e != null && now < e.stunUntil ? e.stunUntil : Long.MIN_VALUE;
    }

    /** True while the entity is in hitstun (server). */
    public static boolean isStunned(LivingEntity entity) {
        return stunnedUntil(entity) != Long.MIN_VALUE;
    }

    /** The victim's chain step n now (0 with no entry or after the reset gap). */
    public static int chain(LivingEntity entity) {
        if (ENTRIES.isEmpty()) {
            return 0;
        }
        long now = entity.level().getGameTime();
        Entry e = live(entity, now);
        return e == null || now >= e.chainUntil ? 0 : e.chain;
    }

    /** Clears the victim's chain (a dodge negated a hit; a perfect dodge). */
    public static void clearChain(LivingEntity entity) {
        Entry e = ENTRIES.isEmpty() ? null : live(entity, entity.level().getGameTime());
        if (e != null) {
            e.chain = 0;
            e.lastTier = null;
            e.chainUntil = Long.MIN_VALUE;
            e.staggerStep = 0;
            e.staggerChainUntil = Long.MIN_VALUE;
        }
    }

    /** The stagger chain step m the next stagger of the entity would be at (0 with no entry or after the reset gap). */
    public static int staggerStep(LivingEntity entity) {
        if (ENTRIES.isEmpty()) {
            return 0;
        }
        Entry e = live(entity, entity.level().getGameTime());
        return e == null || entity.level().getGameTime() >= e.staggerChainUntil ? 0 : e.staggerStep;
    }

    /** The first tick the entity is no longer staggered, or {@link Long#MIN_VALUE} when it is not staggered. */
    public static long staggeredUntil(LivingEntity entity) {
        long now = entity.level().getGameTime();
        Entry e = live(entity, now);
        return e != null && now < e.staggerUntil ? e.staggerUntil : Long.MIN_VALUE;
    }

    /** The first tick hitstun may land again after a stagger (immunity end), or {@link Long#MIN_VALUE} with no entry. */
    public static long immuneUntil(LivingEntity entity) {
        Entry e = live(entity, entity.level().getGameTime());
        return e == null ? Long.MIN_VALUE : e.immuneUntil;
    }

    /** Current poise (lazy regain applied); the maximum for an entity with no entry. Never allocates. */
    public static double current(LivingEntity entity) {
        long now = entity.level().getGameTime();
        Entry e = live(entity, now);
        return e == null ? CombatHooks.poiseMax(entity) : valueAt(entity, e, now);
    }

    /** True while the entity has a poise entry (after the expiry check, which drops a stale one). */
    public static boolean isTracked(LivingEntity entity) {
        return live(entity, entity.level().getGameTime()) != null;
    }

    /** True while the entity is staggered. Also removes a stale speed modifier lazily. */
    public static boolean isStaggered(LivingEntity entity) {
        long now = entity.level().getGameTime();
        Entry e = live(entity, now);
        boolean staggered = e != null && now < e.staggerUntil;
        if (!staggered) {
            clearModifier(entity);
        }
        return staggered;
    }

    /** Number of live entries (tests and diagnostics). */
    public static int trackedCount() {
        return ENTRIES.size();
    }

    // ------------------------------------------------------------------ internals

    @Nullable
    private static Entry live(LivingEntity entity, long now) {
        Entry e = ENTRIES.get(entity.getUUID());
        if (e != null && now - e.lastHit >= DROP_AFTER) {
            ENTRIES.remove(entity.getUUID());
            return null;
        }
        return e;
    }

    private static Entry entry(LivingEntity target, long now) {
        Entry e = live(target, now);
        if (e == null) {
            sweep(now);
            e = new Entry(CombatHooks.poiseMax(target), now);
            ENTRIES.put(target.getUUID(), e);
        }
        return e;
    }

    private static double valueAt(LivingEntity entity, Entry e, long now) {
        long idle = now - e.lastHit - REGAIN_DELAY;
        if (idle <= 0 || e.value >= e.max) {
            return Math.min(e.value, e.max);
        }
        double perTick = e.max / REGAIN_FULL_TICKS * CombatHooks.poiseRegainScale(entity);
        return Math.min(e.max, e.value + perTick * idle);
    }

    private static void sweep(long now) {
        if (now - lastSweep < DROP_AFTER) {
            return;
        }
        lastSweep = now;
        ENTRIES.values().removeIf(e -> now - e.lastHit >= DROP_AFTER);
    }

    /**
     * A shrug (design 15.8): the poise refills as at a stagger and nothing else of a stagger happens. Posts
     * {@link StaggerShrugEvent} and sends {@code castlelib:braced} to the body and its trackers for {@code braceTicks}
     * ({@link StaggerGrace#braceTicks}; the signal is a hold, so a 200-tick send would show on watchers for 10 s).
     */
    private static void shrug(LivingEntity target, @Nullable LivingEntity attacker, Entry e, int step, int braceTicks) {
        e.value = e.max;
        NeoForge.EVENT_BUS.post(new StaggerShrugEvent(target, attacker, step));
        AnimSignals.send(target, BRACED_SIGNAL, braceTicks, 0); // PROVISIONAL(strike-restagger): brace length, not approved by the user
    }

    private static void stagger(LivingEntity target, @Nullable LivingEntity attacker, Entry e, long now, int ticks, int step) {
        e.value = e.max;
        e.staggerUntil = now + ticks;
        e.immuneUntil = StaggerGrace.immuneUntil(target, e.staggerUntil, ticks);
        // the stagger replaces any hitstun and resets the chain (H-2)
        e.stunUntil = Long.MIN_VALUE;
        e.chain = 0;
        e.lastTier = null;
        e.chainUntil = Long.MIN_VALUE;
        AttributeInstance speed = target.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.addOrUpdateTransientModifier(new AttributeModifier(STAGGER_MODIFIER, STAGGER_SPEED,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            StaggerClock.schedule(target, now + ticks);
        }
        if (attacker != null) {
            target.knockback(StaggerGrace.knockback(target, ticks), attacker.getX() - target.getX(), attacker.getZ() - target.getZ());
            target.hurtMarked = true;
        }
        if (target instanceof Player player) {
            player.resetAttackStrengthTicker();
        }
        NeoForge.EVENT_BUS.post(new StaggerEvent(target, attacker, ticks, step));
    }

    private static void clearModifier(LivingEntity entity) {
        AttributeInstance speed = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && speed.hasModifier(STAGGER_MODIFIER)) {
            speed.removeModifier(STAGGER_MODIFIER);
        }
    }

    /**
     * A melee hit: dealt directly by a living causing entity, any damage type (modded weapons count, B4), except thorns,
     * explosions and projectile types.
     */
    static boolean isMelee(DamageSource source) {
        return source.getDirectEntity() instanceof LivingEntity && source.getDirectEntity() == source.getEntity()
                && !source.is(DamageTypes.THORNS) && !source.is(DamageTypeTags.IS_EXPLOSION)
                && !source.is(DamageTypeTags.IS_PROJECTILE);
    }

    static boolean isProjectile(DamageSource source) {
        return source.getDirectEntity() instanceof Projectile || source.is(DamageTypeTags.IS_PROJECTILE);
    }

    private static void drop(Entity entity) {
        if (entity.level().isClientSide()) {
            return;
        }
        ENTRIES.remove(entity.getUUID());
        if (entity instanceof LivingEntity living) {
            clearModifier(living);
        }
        sweep(entity.level().getGameTime());
    }

    // ------------------------------------------------------------------ events

    /** A stunned entity deals no melee damage; nor does a staggered one (rule {@code block_melee}, default on). */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onIncoming(LivingIncomingDamageEvent event) {
        DamageSource source = event.getSource();
        if (event.getEntity().level().isClientSide() || ENTRIES.isEmpty() || !isMelee(source)
                || !(source.getEntity() instanceof LivingEntity attacker)) {
            return;
        }
        // a strike landing on this tick was checked before any blow of the tick: two fighters trade (lq-344 S3a)
        if (dev.movingcastle.castlelib.combat.strike.Strikes.tradesNow(attacker)) {
            return;
        }
        if (isStunned(attacker) || (PoiseData.staggerRules().blockMelee() && isStaggered(attacker))) {
            event.setCanceled(true);
        }
    }

    /** Rule {@code block_use} (default off, C-4): a staggered entity cannot start using an item. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onUseStart(LivingEntityUseItemEvent.Start event) {
        LivingEntity e = event.getEntity();
        if (!ENTRIES.isEmpty() && !e.level().isClientSide() && PoiseData.staggerRules().blockUse() && isStaggered(e)) {
            event.setCanceled(true);
        }
    }

    /** Rule {@code block_use} for instant right-click items (server side). */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        LivingEntity e = event.getEntity();
        if (!ENTRIES.isEmpty() && !e.level().isClientSide() && PoiseData.staggerRules().blockUse() && isStaggered(e)) {
            event.setCanceled(true);
        }
    }

    /** Rule {@code block_projectile_launch} (default off): projectiles owned by a staggered entity do not spawn. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onJoin(EntityJoinLevelEvent event) {
        if (ENTRIES.isEmpty() || event.loadedFromDisk() || event.getLevel().isClientSide()
                || !(event.getEntity() instanceof Projectile projectile) || !PoiseData.staggerRules().blockProjectileLaunch()) {
            return;
        }
        if (projectile.getOwner() instanceof LivingEntity owner && isStaggered(owner)) {
            event.setCanceled(true);
        }
    }

    /**
     * A landed melee, projectile or (traced) spell hit from a living attacker costs the target poise and may stun it.
     * Poise damage = the weapon's poise x the source share (projectiles {@link #PROJECTILE_SHARE}) x the tier's share x
     * the share of the hit vanilla actually dealt: inside the post-hit invulnerability a stronger hit deals only the
     * difference ({@code LivingEntity.hurt}, NeoForge 21.1.265 :1162-1171), so its poise is scaled the same way.
     */
    @SubscribeEvent
    public static void onDamagePost(LivingDamageEvent.Post event) {
        LivingEntity target = event.getEntity();
        DamageSource source = event.getSource();
        if (target.level().isClientSide() || !(source.getEntity() instanceof LivingEntity attacker) || attacker == target) {
            return;
        }
        // A fully blocked hit (shield or perfect block) still reaches actuallyHurt and this event with 0 damage left
        // and the blocked share recorded: it costs the defender no poise and no stun.
        if (event.getBlockedDamage() > 0.0F && event.getNewDamage() <= 0.0F) {
            return;
        }
        HitstunRules rules = PoiseData.hitstunRules();
        boolean melee = isMelee(source);
        boolean projectile = !melee && isProjectile(source);
        // damage before the invulnerability step: what is left plus every reduction taken after it
        double afterInvul = event.getNewDamage();
        for (DamageContainer.Reduction r : DamageContainer.Reduction.values()) {
            if (r != DamageContainer.Reduction.INVULNERABILITY) {
                afterInvul += event.getReduction(r);
            }
        }
        double invul = event.getReduction(DamageContainer.Reduction.INVULNERABILITY);
        double raw = afterInvul + invul;
        if (!melee && !projectile && !HitTiers.isSpellHit(attacker, source)) {
            return;
        }
        HitTiers.Hit tierHit = HitTiers.resolve(attacker, source, raw, projectile, rules);
        double share = projectile ? PROJECTILE_SHARE : 1.0;
        double tierShare = rules.share(tierHit.tier());
        if (rules.shareRelativeToMoveset() && melee && tierHit.movesetNormal() != null) {
            double normal = rules.share(tierHit.movesetNormal());
            tierShare = normal > 0.0 ? tierShare / normal : tierShare;
        }
        double dealt = raw > 0.0 && invul > 0.0 ? Math.max(0.0, afterInvul) / raw : 1.0;
        double amount = CombatHooks.poiseDamage(attacker, attacker.getMainHandItem()) * share * tierShare * dealt;
        StunProfile profile = tierHit.profile();
        landHit(target, amount, attacker, tierHit.tier(), profile,
                profile == null ? PoiseData.stunRules().mobRhythm() : StunProfile.rhythmOf(attacker, PoiseData.stunRules()));
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        drop(event.getEntity());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        drop(event.getEntity());
    }

    @SubscribeEvent
    public static void onTravel(EntityTravelToDimensionEvent event) {
        if (event.getEntity() instanceof LivingEntity living && !living.level().isClientSide() && ENTRIES.containsKey(living.getUUID())
                && isStaggered(living)) {
            dev.movingcastle.castlelib.anim.AnimSignalWiring.staggerEnded(living); // lq-344 S4: the entry goes, so the stagger ends early
        }
        drop(event.getEntity());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        ENTRIES.clear();
        lastSweep = Long.MIN_VALUE;
        StaggerClock.clear();
    }

    /** Mod bus: hands the hooks this part owns to {@link CombatHooks}. */
    @EventBusSubscriber(modid = CastleLib.MODID, bus = EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        private Setup() {
        }

        @SubscribeEvent
        public static void onCommonSetup(FMLCommonSetupEvent event) {
            CombatHooks.setPoiseHit(Poise::hit);
            CombatHooks.setPoiseMax(PoiseData::maxFor);
        }
    }

    /**
     * One-shot removal of stagger speed modifiers. Registered on the game bus only while a removal is pending; the
     * listener unregisters itself when the queue empties, so an idle server carries no tick listener.
     */
    static final class StaggerClock {
        private record Pending(LivingEntity entity, long due) {
        }

        private static final List<Pending> PENDING = new ArrayList<>();
        private static StaggerClock instance;

        private StaggerClock() {
        }

        static void schedule(LivingEntity entity, long due) {
            PENDING.add(new Pending(entity, due));
            if (instance == null) {
                instance = new StaggerClock();
                NeoForge.EVENT_BUS.register(instance);
            }
        }

        static void clear() {
            PENDING.clear();
            if (instance != null) {
                NeoForge.EVENT_BUS.unregister(instance);
                instance = null;
            }
        }

        @SubscribeEvent
        public void onServerTick(ServerTickEvent.Post event) {
            Iterator<Pending> it = PENDING.iterator();
            while (it.hasNext()) {
                Pending p = it.next();
                LivingEntity entity = p.entity();
                if (entity.isRemoved()) {
                    it.remove();
                } else if (entity.level().getGameTime() >= p.due()) {
                    it.remove();
                    if (!isStaggered(entity)) {
                        clearModifier(entity);
                        dev.movingcastle.castlelib.anim.AnimSignalWiring.staggerEnded(entity); // lq-344 S4: the stagger ran out
                    }
                }
            }
            if (PENDING.isEmpty()) {
                clear();
            }
        }
    }
}
