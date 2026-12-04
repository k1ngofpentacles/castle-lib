package dev.movingcastle.castlelib.combat.strike;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.anim.AnimSignalNet;
import dev.movingcastle.castlelib.anim.AnimSignalPayloads;
import dev.movingcastle.castlelib.anim.AnimSignalWiring;
import dev.movingcastle.castlelib.api.anim.AnimSignals;
import dev.movingcastle.castlelib.combat.CombatHooks;
import dev.movingcastle.castlelib.combat.hitstun.HitTiers;
import dev.movingcastle.castlelib.combat.moveset.Movesets;
import dev.movingcastle.castlelib.combat.poise.Poise;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.CriticalHitEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.SweepAttackEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The server half of the strike wind-up (lq-344 S3a; design castle-lib-strike-windup sections 3, 5, 9). The mixin wrap
 * around the interact handler's one {@code player.attack(entity)} call hands the click to {@link #intercept}: a click that
 * qualifies queues a {@link PendingStrike} on the {@link CombatClock} and tells the watchers; the blow lands W ticks later
 * through vanilla's own {@code Player.attack}, with the attack-strength ticker the click had.
 *
 * <p>Idle cost: nothing here ticks. A player's state (a side counter) exists only after its first queued strike or refusal and
 * goes at logout.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class Strikes {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib/strike");

    /** Item tag: items whose blow is always instant (a command item, a gun). */
    public static final TagKey<Item> INSTANT_ITEMS = TagKey.create(Registries.ITEM, id("instant_strike"));
    /** Entity type tag: targets hit at once. */
    public static final TagKey<EntityType<?>> INSTANT_TARGETS = TagKey.create(Registries.ENTITY_TYPE, id("instant_strike_targets"));

    public static final ResourceLocation STRIKE = AnimSignalWiring.STRIKE;
    public static final ResourceLocation STRIKE_LAND = AnimSignalWiring.STRIKE_LAND;

    /** Longest wind-up in ticks (the ring has 32 buckets). */
    public static final int MAX_WINDUP = StrikeClicks.MAX_WINDUP;
    /** The target must be within this many degrees either side of the attacker's yaw at the landing (design section 5). */
    public static final double FACING_DEGREES = 75.0;

    /** Per player: the strike pending and the counter that gives each queued strike its side. */
    private static final class State {
        PendingStrike pending;
        int counter;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();

    /** What the landing in progress reports (the attack runs on one thread; null outside a landing). */
    private static ServerPlayer landing;
    private static boolean landingCrit;
    private static boolean landingSweep;

    private Strikes() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, path);
    }

    private static State state(ServerPlayer player) {
        return STATES.computeIfAbsent(player.getUUID(), k -> new State());
    }

    // ------------------------------------------------------------------ the click

    /**
     * Called from the wrapped call with the interact packet's player and target. True: the click was taken (queued or
     * refused), do not attack now; false: call through to vanilla's {@code attack} at once.
     */
    public static boolean intercept(ServerPlayer player, Entity target) {
        instantSmashPlayer = null; // before any early return: a stale mark (a throwing attack) never sends a later landing
        ItemStack stack = player.getMainHandItem();
        boolean instantItem = stack.isEmpty() || stack.is(INSTANT_ITEMS);
        Optional<StrikeSpec> spec = !StrikeConfig.playersOn() || instantItem ? Optional.empty() : Movesets.strike(stack);
        // the shared predicate (S3b's client asks the same): mode, fake player, living target, instant tags, W above 0, gliding
        // (LivingEntity.isFallFlying)
        if (StrikeClicks.instant(StrikeConfig.playersOn(), player instanceof FakePlayer, target instanceof LivingEntity,
                target.getType().is(INSTANT_TARGETS), stack.isEmpty(), stack.is(INSTANT_ITEMS),
                spec.isPresent() ? spec.get().windup() : 0, player.isFallFlying())) {
            return false;
        }
        LivingEntity living = (LivingEntity) target;
        // a mace smash: the moveset names a smash tier and vanilla's own test holds (MaceItem.java:197-198, shared with HitTiers)
        boolean smash = HitTiers.smashClick(player);
        int baseWindup = StrikeClicks.baseWindup(smash, spec.get().windup(), spec.get().smashWindup());
        if (!smash && stack.getItem() instanceof MaceItem && MaceItem.canSmashAttack(player)) {
            return false; // a smash the moveset names no tier for: vanilla at once
        }
        State st = state(player);
        if (st.pending != null) {
            refuse(player, st);
            return true;
        }
        // the existing states: Poise.isStunned (hitstun), Poise.isStaggered
        if (Poise.isStunned(player) || Poise.isStaggered(player)) {
            refuse(player, st);
            return true;
        }
        if (StrikeClicks.instantSmash(smash, baseWindup)) {
            // an instant smash: vanilla attacks at once; the watchers still get strike now and strike_land after the attack
            // (the wrap calls afterInstant), and the side counter advances
            int side = st.counter & 1;
            st.counter++;
            AnimSignals.sendToTrackers(player, STRIKE, AnimSignalWiring.ONE_SHOT_TICKS, StrikeVariant.arg(StrikeVariant.SMASH, side));
            instantSmashPlayer = player;
            instantSmashSide = side;
            return false;
        }
        int windup = StrikeClicks.scaled(baseWindup, CombatHooks.windupScale(player));
        StrikeEvent.Start start = new StrikeEvent.Start(player, living, stack, windup);
        NeoForge.EVENT_BUS.post(start);
        if (start.isCanceled()) {
            refuse(player, st);
            return true;
        }
        windup = Math.min(start.getWindup(), MAX_WINDUP);
        if (windup <= 0) {
            return false;
        }
        ServerLevel level = player.serverLevel();
        int variant = StrikeVariant.of(player, living);
        int side = st.counter & 1;
        st.counter++;
        PendingStrike p = new PendingStrike(player, living, level, stack.copy(), player.attackStrengthTicker, side,
                level.getGameTime() + windup);
        st.pending = p;
        // the recharge counts from the click: vanilla resets the ticker inside attack(), which now runs at the landing, and
        // nothing else does on the server (ServerGamePacketListenerImpl.handleAnimate only calls resetLastActionTime and swing,
        // javap on the NeoForm jar). Without this every later click read a full charge (exec review of S3a)
        player.resetAttackStrengthTicker();
        CombatClock.schedule(p);
        AnimSignals.sendToTrackers(player, STRIKE, windup, StrikeVariant.arg(variant, side));
        return true;
    }

    /** The instant smash whose vanilla attack the wrap is about to run (null otherwise). */
    private static ServerPlayer instantSmashPlayer;
    private static int instantSmashSide;

    /** Called by the wrap after a call-through attack: sends the landing signal of an instant smash. */
    public static void afterInstant(ServerPlayer player) {
        if (instantSmashPlayer == player) {
            instantSmashPlayer = null;
            AnimSignals.send(player, STRIKE_LAND, AnimSignalWiring.ONE_SHOT_TICKS, StrikeVariant.arg(StrikeVariant.SMASH, instantSmashSide));
        }
    }

    /** Tells the attacker's client its click was refused, with the server's next side. Does not advance the counter. */
    private static void refuse(ServerPlayer player, State st) {
        AnimSignalNet.sendToPlayer(player, new AnimSignalPayloads.StrikeRefusedPayload(st.counter & 1));
    }

    /** The strike pending for the player, or null (tests). */
    public static PendingStrike pendingOf(ServerPlayer player) {
        State st = STATES.get(player.getUUID());
        return st == null ? null : st.pending;
    }

    /** The side the player's next queued strike will carry (tests). */
    public static int nextSide(ServerPlayer player) {
        State st = STATES.get(player.getUUID());
        return st == null ? 0 : st.counter & 1;
    }

    // ------------------------------------------------------------------ the landing

    /** Lands the strikes due on one tick: every check first, then every attack. */
    static void landAll(List<PendingStrike> due) {
        List<PendingStrike> go = new ArrayList<>(due.size());
        for (PendingStrike p : due) {
            State st = STATES.get(p.attacker().getUUID());
            if (st != null && st.pending == p) {
                st.pending = null;
            }
            if (check(p)) {
                go.add(p);
            }
        }
        // two fighters who land on one tick trade: an attacker free to strike when the tick began keeps its blow even if an
        // earlier blow of the tick stuns it (Poise.onIncoming asks tradesNow); the stun applies to what comes after
        for (PendingStrike p : go) {
            if (!Poise.isStunned(p.attacker()) && !Poise.isStaggered(p.attacker())) {
                TRADERS.add(p.attacker());
            }
        }
        try {
            for (PendingStrike p : go) {
                attack(p);
            }
        } finally {
            TRADERS.clear();
        }
    }

    private static final List<ServerPlayer> TRADERS = new ArrayList<>(2);

    /** True while the landing phase runs and {@code attacker} was free to strike when the tick began. */
    public static boolean tradesNow(LivingEntity attacker) {
        if (TRADERS.isEmpty()) {
            return false;
        }
        for (int i = 0; i < TRADERS.size(); i++) {
            if (TRADERS.get(i) == attacker) {
                return true;
            }
        }
        return false;
    }

    /** The landing checks, in the design's order; true when the blow goes ahead. A failed check posts the miss. */
    private static boolean check(PendingStrike p) {
        ServerPlayer attacker = p.attacker();
        LivingEntity target = p.target();
        if (!attacker.isAlive() || attacker.isRemoved() || attacker.level() != p.level()) {
            miss(p, StrikeEvent.Reason.DIED_OR_LEFT, false);
            return false;
        }
        if (!ItemStack.isSameItem(attacker.getMainHandItem(), p.stack())) {
            miss(p, StrikeEvent.Reason.ITEM_CHANGED, true);
            return false;
        }
        if (!target.isAlive() || target.isRemoved() || target.level() != p.level()) {
            miss(p, StrikeEvent.Reason.TARGET_GONE, true);
            return false;
        }
        // vanilla's own reach rule (ServerGamePacketListenerImpl.java:1557-1558), so Sable's and other mods' changes apply
        if (!attacker.canInteractWithEntity(target.getBoundingBox(), 1.0)) {
            miss(p, StrikeEvent.Reason.OUT_OF_REACH, true);
            return false;
        }
        if (!facing(attacker, target)) {
            miss(p, StrikeEvent.Reason.NOT_FACING, true);
            return false;
        }
        StrikeEvent.Land land = new StrikeEvent.Land(attacker, target);
        NeoForge.EVENT_BUS.post(land);
        if (land.isCanceled()) {
            miss(p, null, true);
            return false;
        }
        return true;
    }

    /** Yaw only: the target within {@link #FACING_DEGREES} either side of the attacker's look (design section 5). */
    public static boolean facing(Entity attacker, Entity target) {
        double dx = target.getX() - attacker.getX();
        double dz = target.getZ() - attacker.getZ();
        if (dx * dx + dz * dz < 1.0E-7) {
            return true;
        }
        float toTarget = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
        return Math.abs(Mth.wrapDegrees(toTarget - attacker.getYRot())) <= FACING_DEGREES;
    }

    /** A miss: no attack, the event with its reason (null: a cancelled Land posts none), the landing signal with variant 5. */
    private static void miss(PendingStrike p, StrikeEvent.Reason reason, boolean signal) {
        if (reason != null) {
            NeoForge.EVENT_BUS.post(new StrikeEvent.Cancelled(p.attacker(), p.target(), reason));
        }
        if (signal) {
            AnimSignals.send(p.attacker(), STRIKE_LAND, AnimSignalWiring.ONE_SHOT_TICKS, StrikeVariant.arg(StrikeVariant.MISS, p.side()));
        }
    }

    /** The blow: the click's charge in, vanilla's attack, the server's ticker back. */
    private static void attack(PendingStrike p) {
        ServerPlayer attacker = p.attacker();
        LivingEntity target = p.target();
        int saved = attacker.attackStrengthTicker;
        attacker.attackStrengthTicker = p.ticker();
        try {
            // what vanilla keeps in locals is read before the attack: sprint (it sets sprinting false after the knockback)
            // and the shield; crit and sweep come from NeoForge's events fired inside the attack
            boolean charged = StrikeVariant.charged(attacker);
            boolean sprint = charged && attacker.isSprinting();
            boolean guard = StrikeVariant.guardBreak(attacker, target);
            boolean smash = HitTiers.smashClick(attacker); // read before: the mace resets the fall distance in its hit
            landing = attacker;
            landingCrit = false;
            landingSweep = false;
            attacker.attack(target);
            int variant;
            if (guard && target.isAlive() && !target.isBlocking()) {
                variant = StrikeVariant.GUARD_BREAK; // the shield was disabled: the use stopped
            } else if (smash) {
                variant = StrikeVariant.SMASH;
            } else if (landingCrit) {
                variant = StrikeVariant.CRIT;
            } else if (sprint) {
                variant = StrikeVariant.SPRINT;
            } else if (landingSweep) {
                variant = StrikeVariant.SWEEP;
            } else {
                variant = StrikeVariant.PLAIN;
            }
            AnimSignals.send(attacker, STRIKE_LAND, AnimSignalWiring.ONE_SHOT_TICKS, StrikeVariant.arg(variant, p.side()));
        } catch (RuntimeException e) {
            LOG.error("Castle Lib: the strike of {} threw", attacker.getGameProfile().getName(), e);
        } finally {
            landing = null;
            attacker.attackStrengthTicker = saved;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onCrit(CriticalHitEvent event) {
        if (landing != null && event.getEntity() == landing) {
            landingCrit = event.isCriticalHit();
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onSweep(SweepAttackEvent event) {
        if (landing != null && event.getEntity() == landing) {
            landingSweep = event.isSweeping();
        }
    }

    // ------------------------------------------------------------------ lifecycle

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        STATES.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        reset();
    }

    /** Forgets every pending strike and counter, and stops the clock (server stop, tests). */
    public static void reset() {
        STATES.clear();
        CombatClock.clear();
        landing = null;
    }

    /** Startup check: was the wrap applied? One log line, either way. A wrap that did not apply means no strike ever queues. */
    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        if (!wrapApplied()) {
            LOG.warn("Castle Lib: the strike wind-up wrap did not apply to the interact handler; strikes are off (fail closed)");
        }
    }

    /** True when the interact handler class carries the wrap's handler (the mixin merged it; MixinExtras adds a wrapOperation method). */
    public static boolean wrapApplied() {
        try {
            Class<?> c = Class.forName("net.minecraft.server.network.ServerGamePacketListenerImpl$1");
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (m.getName().contains("castlelib$strikeWrap")) {
                    return true;
                }
            }
        } catch (ReflectiveOperationException | LinkageError e) {
            LOG.warn("Castle Lib: could not inspect the interact handler: {}", e.toString());
        }
        return false;
    }
}
