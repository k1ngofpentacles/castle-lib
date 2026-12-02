package dev.movingcastle.castlelib.combat.poise;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.combat.CombatHooks;
import dev.movingcastle.castlelib.combat.stagger.StaggerGrace;
import net.minecraft.resources.ResourceLocation;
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

    public static final ResourceLocation STAGGER_MODIFIER = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "stagger");

    private static final class Entry {
        final double max;
        /** Poise as of {@link #lastHit}. */
        double value;
        long lastHit;
        long staggerUntil = Long.MIN_VALUE;
        /** No new stagger before this tick (card S-2, {@link StaggerGrace}). */
        long graceUntil = Long.MIN_VALUE;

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

    /** Deals {@code amount} poise damage to {@code target}; staggers it at 0. The entry point for parry and other mods. */
    public static void hit(LivingEntity target, double amount, @Nullable LivingEntity attacker) {
        if (target == null || target.level().isClientSide() || !(amount > 0.0) || !target.isAlive()) {
            return;
        }
        long now = target.level().getGameTime();
        Entry e = live(target, now);
        if (e == null) {
            sweep(now);
            e = new Entry(CombatHooks.poiseMax(target), now);
            ENTRIES.put(target.getUUID(), e);
        }
        if (NO_POISE_DAMAGE_WHILE_STAGGERED && now < e.staggerUntil) {
            e.lastHit = now;
            return;
        }
        e.value = valueAt(target, e, now) - amount;
        e.lastHit = now;
        if (e.value <= 0.0) {
            int ticks = StaggerGrace.staggerTicks(target, now, e.graceUntil);
            if (ticks > 0) {
                stagger(target, attacker, e, now, ticks);
            } else {
                // inside the grace: poise drains but floors at 0 and cannot stagger until the grace ends
                e.value = 0.0;
            }
        }
    }

    /** The first tick the entity is no longer staggered, or {@link Long#MIN_VALUE} when it is not staggered. */
    public static long staggeredUntil(LivingEntity entity) {
        long now = entity.level().getGameTime();
        Entry e = live(entity, now);
        return e != null && now < e.staggerUntil ? e.staggerUntil : Long.MIN_VALUE;
    }

    /** The first tick a new stagger may start again (grace end), or {@link Long#MIN_VALUE} with no entry. */
    public static long graceUntil(LivingEntity entity) {
        Entry e = live(entity, entity.level().getGameTime());
        return e == null ? Long.MIN_VALUE : e.graceUntil;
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

    private static void stagger(LivingEntity target, @Nullable LivingEntity attacker, Entry e, long now, int ticks) {
        e.value = e.max;
        e.staggerUntil = now + ticks;
        e.graceUntil = StaggerGrace.graceUntil(target, e.staggerUntil);
        AttributeInstance speed = target.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.addOrUpdateTransientModifier(new AttributeModifier(STAGGER_MODIFIER, STAGGER_SPEED,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            StaggerClock.schedule(target, now + ticks);
        }
        if (attacker != null) {
            target.knockback(STAGGER_KNOCKBACK, attacker.getX() - target.getX(), attacker.getZ() - target.getZ());
            target.hurtMarked = true;
        }
        if (target instanceof Player player) {
            player.resetAttackStrengthTicker();
        }
        NeoForge.EVENT_BUS.post(new StaggerEvent(target, attacker, ticks));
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

    /** A staggered entity deals no melee damage (rule {@code block_melee}, default on). */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onIncoming(LivingIncomingDamageEvent event) {
        DamageSource source = event.getSource();
        if (event.getEntity().level().isClientSide() || ENTRIES.isEmpty() || !isMelee(source)
                || !PoiseData.staggerRules().blockMelee()) {
            return;
        }
        if (source.getEntity() instanceof LivingEntity attacker && isStaggered(attacker)) {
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

    /** A landed melee or projectile hit from a living attacker costs the target poise. */
    @SubscribeEvent
    public static void onDamagePost(LivingDamageEvent.Post event) {
        LivingEntity target = event.getEntity();
        DamageSource source = event.getSource();
        if (target.level().isClientSide() || !(source.getEntity() instanceof LivingEntity attacker) || attacker == target) {
            return;
        }
        // A fully blocked hit (shield or perfect block) still reaches actuallyHurt and this event with 0 damage left
        // and the blocked share recorded: it costs the defender no poise.
        if (event.getBlockedDamage() > 0.0F && event.getNewDamage() <= 0.0F) {
            return;
        }
        double share;
        if (isMelee(source)) {
            share = 1.0;
        } else if (isProjectile(source)) {
            share = PROJECTILE_SHARE;
        } else {
            return;
        }
        double amount = CombatHooks.poiseDamage(attacker, attacker.getMainHandItem()) * share;
        hit(target, amount, attacker);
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
                    }
                }
            }
            if (PENDING.isEmpty()) {
                clear();
            }
        }
    }
}
