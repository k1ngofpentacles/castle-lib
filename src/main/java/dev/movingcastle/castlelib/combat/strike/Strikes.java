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
import dev.movingcastle.castlelib.combat.hitstun.HitTier;
import dev.movingcastle.castlelib.combat.hitstun.HitTiers;
import dev.movingcastle.castlelib.combat.moveset.Movesets;
import dev.movingcastle.castlelib.combat.posture.PostureTracker;
import dev.movingcastle.castlelib.combat.posture.StrikeMovement;
import dev.movingcastle.castlelib.combat.poise.Poise;
import dev.movingcastle.castlelib.combat.poise.PoiseData;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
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
        instantPlayer = null; // before any early return: a stale mark (a throwing attack) never sends a later landing
        if (instantCrit) { // a stale instant-crit mark (a throwing attack) never leaves the landing reads set
            instantCrit = false;
            instantTarget = null;
            landing = null;
        }
        // PROVISIONAL(roll-hands-busy): no attack while rolling (the client does not send one; a crafted packet is taken and dropped here, nothing queued,
        // nothing spent, vanilla's attack not called). The gate is RollGate's one question.
        if (dev.movingcastle.castlelib.combat.dodge.RollGate.isRolling(player)) {
            return true;
        }
        ItemStack stack = player.getMainHandItem();
        // lq-344 S3f, DECIDED(bare-hand-strike-signal): a bare-hand punch is vanilla at once, but sends strike + strike_land like an
        // instant smash (the clip lane tells a punch from digging by the signal). Never queued: no PendingStrike.
        if (StrikeClicks.fist(StrikeConfig.playersOn(), player instanceof FakePlayer, target instanceof LivingEntity,
                target.getType().is(INSTANT_TARGETS), stack.isEmpty(), player.isFallFlying())) {
            State fs = state(player);
            if (Poise.isStunned(player) || Poise.isStaggered(player)) {
                refuse(player, fs); // cut the attacker's own clip; the attack still calls through and Poise cancels it
                return false;
            }
            int side = fs.counter & 1;
            fs.counter++;
            int arg = StrikeVariant.arg(StrikeVariant.of(player, (LivingEntity) target), side);
            AnimSignals.sendToTrackers(player, STRIKE, AnimSignalWiring.ONE_SHOT_TICKS, arg);
            instantPlayer = player;
            instantArg = arg;
            return false;
        }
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
        // lq-398: a crit click (vanilla's crit test holds now) with crit_windup 0 is instant, so the crit lands
        boolean charged = StrikeVariant.charged(player);
        boolean crit = StrikeClicks.critClick(smash, charged, StrikeVariant.critConditions(player, living), player.isSprinting());
        int baseWindup = StrikeClicks.baseWindup(smash, crit, spec.get().windup(), spec.get().smashWindup(), spec.get().critWindup());
        if (!smash && stack.getItem() instanceof MaceItem && MaceItem.canSmashAttack(player)) {
            return false; // a smash the moveset names no tier for: vanilla at once
        }
        State st = state(player);
        long clickTick = player.level().getGameTime();
        // the existing states: Poise.isStunned (hitstun), Poise.isStaggered
        boolean stunned = Poise.isStunned(player) || Poise.isStaggered(player);
        // combat slice 1b: a posture weapon's click while its blow is pending, or while the last one still recovers, is stored and
        // thrown at the chain tick instead of refused; everything else keeps today's rule (a second click is refused)
        PendingStrike held = st.pending;
        boolean chainable = held != null && held.cancelled() == null && held.postureEnd() != null && !held.chainMarker();
        // combat slice 1c: the movement the client sent with this click (taken once; none is "standing")
        PostureTracker.Decision chain = stunned || smash || crit || (held != null && !chainable) ? PostureTracker.Decision.NONE
                : PostureTracker.onClick(player, stack, clickTick, chainable ? held : null, StrikeMovement.take(player, clickTick));
        if (chain.kind() == PostureTracker.Kind.BUFFER) {
            PendingStrike marker = new PendingStrike(player, living, player.serverLevel(), stack.copy(), 0, 0, chain.startAt(), StrikeVariant.PLAIN,
                    player.getYRot(), 0.0, 0, 0);
            marker.chainMarker(true);
            PostureTracker.buffer(player, living, clickTick, chain, marker);
            CombatClock.schedule(marker);
            return true;
        }
        if (st.pending != null || stunned) {
            refuse(player, st);
            return true;
        }
        if (StrikeClicks.instantSmash(smash, baseWindup)) {
            PostureTracker.onInstant(player, stack, clickTick); // combat slice 1b: the smash counts as a blow, the weapon ends low
            // an instant smash: vanilla attacks at once; the watchers still get strike now and strike_land after the attack
            // (the wrap calls afterInstant), and the side counter advances
            int side = st.counter & 1;
            st.counter++;
            AnimSignals.sendToTrackers(player, STRIKE, AnimSignalWiring.ONE_SHOT_TICKS, StrikeVariant.arg(StrikeVariant.SMASH, side));
            instantPlayer = player;
            instantArg = StrikeVariant.arg(StrikeVariant.SMASH, side);
            return false;
        }
        if (StrikeClicks.instantBlow(smash, crit, baseWindup)) {
            PostureTracker.onInstant(player, stack, clickTick); // combat slice 1b: the falling blow counts as a blow, the weapon ends low
            // an instant crit (lq-398): as the instant smash, with the click's variant for the watchers; the landing's variant is
            // what vanilla's attack did, read in afterInstant (what vanilla keeps in locals is read here, before the attack)
            int side = st.counter & 1;
            st.counter++;
            AnimSignals.sendToTrackers(player, STRIKE, AnimSignalWiring.ONE_SHOT_TICKS, StrikeVariant.arg(StrikeVariant.of(player, living), side));
            instantPlayer = player;
            instantArg = StrikeVariant.arg(StrikeVariant.PLAIN, side);
            instantCrit = true;
            instantGuard = StrikeVariant.guardBreak(player, living);
            instantTarget = living;
            landing = player;
            landingCrit = false;
            landingSweep = false;
            return false;
        }
        // combat slice 1a: a weapon whose moveset carries a postures block takes its click-to-hit time from the table by where the
        // weapon is now (raised or carried), not from the length rule; a smash or a crit click keeps its own wind-up
        // (1b: the decision above already read the table: START carries the plan; NONE for a smash or crit click and a weapon without one)
        PostureTracker.Plan posture = chain.kind() == PostureTracker.Kind.START ? chain.plan() : null;
        if (posture != null) {
            baseWindup = posture.ticks();
        }
        return launch(player, living, stack, st, spec.get(), baseWindup, posture, clickTick);
    }

    /**
     * Queues one blow of a player: {@link StrikeEvent.Start}, the pending strike due at {@code now} + the wind-up, the recharge reset,
     * the {@code strike} signal to the watchers. True: the library took the click (queued, or refused by a cancelled Start); false: the
     * wind-up came to 0, so the caller attacks at once. {@code now} is the tick the blow starts: the click, or for a chained blow the
     * tick it was thrown.
     */
    private static boolean launch(ServerPlayer player, LivingEntity living, ItemStack stack, State st, StrikeSpec sp, int baseWindup,
                                  PostureTracker.Plan posture, long now) {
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
        // S3c: the facing at the click (the steer limit), the weapon's limit, the delivery and the hold (a delivery longer than the
        // wind-up is cut to it: the whole wind-up is then the delivery)
        PendingStrike p = new PendingStrike(player, living, level, stack.copy(), player.attackStrengthTicker, side,
                now + windup, variant, player.getYRot(), sp.trackDeg(), Math.min(sp.delivery(), windup), sp.hold());
        if (posture != null) {
            p.posture(posture.from(), posture.blow().ends(), posture.blowName());
            p.reachExtra(posture.reach());
        }
        st.pending = p;
        // the recharge counts from the click: vanilla resets the ticker inside attack(), which now runs at the landing, and
        // nothing else does on the server (ServerGamePacketListenerImpl.handleAnimate only calls resetLastActionTime and swing,
        // javap on the NeoForm jar). Without this every later click read a full charge (exec review of S3a)
        player.resetAttackStrengthTicker();
        CombatClock.schedule(p);
        // combat slice part 2: a posture blow names itself to the watchers (bits 4..7 of the argument, PostureBlows) so they draw it pose to pose
        int signalArg = StrikeVariant.arg(variant, side);
        if (posture != null) {
            signalArg = dev.movingcastle.castlelib.combat.posture.PostureBlows.encode(signalArg, posture.blowName());
        }
        AnimSignals.sendToTrackers(player, STRIKE, windup, signalArg);
        if (posture != null && posture.predicted() != posture.ticks()) {
            // combat slice 1c (decisions.md:1070): the own client predicted another length (the guard rose at the click, or the movement it
            // claimed did not count): tell it the real one; no message when they agree
            AnimSignalNet.sendToPlayer(player, new AnimSignalPayloads.StrikeLengthPayload(posture.ticks()));
        }
        return true;
    }

    /**
     * A chain marker is due (combat slice 1b): throws the blow its buffer stored, as a click made now would have, with the recharge
     * of this tick. Nothing is thrown when the buffer was replaced or cleared since, or the player can no longer strike.
     */
    private static void throwBuffered(PendingStrike marker) {
        if (!(marker.attacker() instanceof ServerPlayer player)) {
            return;
        }
        PostureTracker.Buffer b = PostureTracker.take(player, marker);
        if (b == null) {
            return;
        }
        State st = state(player);
        ItemStack stack = player.getMainHandItem();
        Optional<StrikeSpec> spec = StrikeConfig.playersOn() ? Movesets.strike(stack) : Optional.empty();
        boolean ok = player.isAlive() && !player.isRemoved() && player.level() == marker.level() && spec.isPresent()
                && ItemStack.isSameItem(stack, marker.stack()) && !Poise.isStunned(player) && !Poise.isStaggered(player) && st.pending == null;
        // 1c: the movement validated at the click is the blow's (the velocity at the throw is not asked); the client's predicted ticks ride along
        PostureTracker.Plan plan = ok ? PostureTracker.plan(player, stack, marker.due(), b.move(), b.move(), null) : null;
        if (plan != null) {
            plan = plan.withPredicted(b.predicted());
        }
        if (plan == null || !launch(player, b.target(), stack, st, spec.get(), plan.ticks(), plan, marker.due())) {
            PostureTracker.notifyCleared(player);
        }
    }

    /** The instant strike (an instant smash or a bare-hand punch) whose vanilla attack the wrap is about to run (null otherwise), and its argument. */
    private static ServerPlayer instantPlayer;
    private static int instantArg;
    /** An instant crit (lq-398): its landing variant is read from what vanilla's attack did; its pre-attack reads and target. */
    private static boolean instantCrit;
    private static boolean instantGuard;
    private static LivingEntity instantTarget;

    /** Called by the wrap after a call-through attack: sends the landing signal of an instant strike, with the click's argument. */
    public static void afterInstant(ServerPlayer player) {
        afterInstant(player, true);
    }

    /**
     * {@link #afterInstant(ServerPlayer)} for the wrap's {@code finally} (lq-393a, triage windup-crit-ward-bodyview row 7):
     * {@code completed} false means vanilla's attack threw, so the marks are reset and no landing signal is sent. The reset
     * itself is in a {@code finally}, so nothing later in this method can leave {@code instantCrit}, {@code instantTarget} or
     * {@code landing} set.
     */
    public static void afterInstant(ServerPlayer player, boolean completed) {
        if (instantPlayer == player) {
            instantPlayer = null;
            if (!completed) {
                instantCrit = false;
                instantTarget = null;
                landing = null;
                return;
            }
            if (instantCrit) {
                instantCrit = false;
                LivingEntity target = instantTarget;
                try {
                    afterInstantCrit(target);
                } finally {
                    instantTarget = null;
                    landing = null;
                }
            }
            AnimSignals.send(player, STRIKE_LAND, AnimSignalWiring.ONE_SHOT_TICKS, instantArg);
        }
    }

    /** The landing's variant of an instant crit, from what vanilla's attack did. */
    private static void afterInstantCrit(LivingEntity target) {
        // the landing's order (see attack): guard_break, crit, sprint, sweep, plain; sprint was ruled out at the click
        int variant;
        if (instantGuard && target != null && target.isAlive() && !target.isBlocking()) {
            variant = StrikeVariant.GUARD_BREAK;
        } else if (landingCrit) {
            variant = StrikeVariant.CRIT;
        } else if (landingSweep) {
            variant = StrikeVariant.SWEEP;
        } else {
            variant = StrikeVariant.PLAIN;
        }
        instantArg = StrikeVariant.arg(variant, StrikeVariant.sideOf(instantArg));
    }

    /** Tells the attacker's client its click was refused, with the server's next side. Does not advance the counter. */
    private static void refuse(ServerPlayer player, State st) {
        AnimSignalNet.sendToPlayer(player, new AnimSignalPayloads.StrikeRefusedPayload(st.counter & 1));
    }

    /** The strike pending for the player, or null (tests). */
    public static PendingStrike pendingOf(LivingEntity player) {
        State st = STATES.get(player.getUUID());
        return st == null ? null : st.pending;
    }

    // ------------------------------------------------------------------ cancels and the hold (lq-344 S3c)

    /** The hold a strike in the delivery has at least: a light hit is braced once the arm is coming down (design 15.4). */
    public static int deliveryHold() {
        return StrikeRules.params().deliveryHold(); // 6 shipped (strike_rules.json): a light hit (5) never interrupts the arm coming down
    }

    /** The player's (or, lq-344 S4, the mob's) strike that is still loading (queued, not cancelled, not yet due), or null. Never allocates. */
    public static PendingStrike loading(LivingEntity striker) {
        if (STATES.isEmpty()) {
            return null;
        }
        State st = STATES.get(striker.getUUID());
        PendingStrike p = st == null ? null : st.pending;
        return p != null && p.cancelled() == null && striker.level().getGameTime() < p.due() ? p : null;
    }

    /** True from the commit point (the start of the delivery) on; false before it or with no strike loading. */
    public static boolean pastCommit(ServerPlayer player) {
        PendingStrike p = loading(player);
        return p != null && player.level().getGameTime() >= p.commitPoint();
    }

    /**
     * The shortest stun that interrupts this loading strike now: its hold, at least {@link #deliveryHold} in the delivery, at most
     * the medium base minus 1 (so the first medium hit of a chain always interrupts, whatever a pack tunes).
     */
    public static int holdNow(PendingStrike p, long now, int mediumBase) {
        int hold = p.hold();
        if (now >= p.commitPoint()) {
            hold = Math.max(hold, deliveryHold());
        }
        return Math.min(hold, Math.max(1, mediumBase - 1));
    }

    /**
     * The one lookup {@code Poise.stun} makes when a hit would stun (ticks above 0): true when the victim has a strike loading
     * and the stun is shorter than its hold, so the hit is poised through (the caller takes the braced path: no stun, no
     * hitstun event). Posts {@link StrikeEvent.PoisedThrough}. False for anyone merely holding a weapon, and for a stun of the
     * hold or longer (which then cancels the strike: {@link StrikeCancels#onHitstun}).
     */
    public static boolean poisedThrough(LivingEntity victim, LivingEntity hitter, HitTier tier, int ticks, int chain) {
        if (STATES.isEmpty()) {
            return false;
        }
        PendingStrike p = loading(victim);
        if (p == null) {
            return false;
        }
        long now = victim.level().getGameTime();
        if (ticks >= holdNow(p, now, PoiseData.hitstunRules().base(HitTier.MEDIUM))) {
            return false;
        }
        NeoForge.EVENT_BUS.post(new StrikeEvent.PoisedThrough(victim, hitter, tier, ticks, chain));
        return true;
    }

    /**
     * Cancels the player's loading strike for {@code reason} (HIT, STAGGER, DODGE, FEINT, ITEM_CHANGED, DIED_OR_LEFT): posts
     * {@link StrikeEvent.Cancelled} now and, but for a death, cuts the strike clip for the watchers and the attacker (a
     * duration-0 {@code castlelib:strike} with the strike's own argument). The strike stays queued until its due tick, so no new
     * strike can start before it would have landed, and the recharge stays as the click set it. False when nothing was loading.
     */
    public static boolean cancel(LivingEntity player, StrikeEvent.Reason reason) {
        PendingStrike p = loading(player);
        if (p == null) {
            return false;
        }
        p.cancel(reason);
        PostureTracker.clearBuffer(player); // combat slice 1b: a blow that never lands has no posture to chain from
        NeoForge.EVENT_BUS.post(new StrikeEvent.Cancelled(p.attacker(), p.target(), reason));
        if (reason != StrikeEvent.Reason.DIED_OR_LEFT) {
            AnimSignalNet.cancel(player, STRIKE, dev.movingcastle.castlelib.combat.posture.PostureBlows.encode(StrikeVariant.arg(p.variant(), p.side()), p.postureBlow()));
        }
        return true;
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
            if (p.chainMarker()) {
                throwBuffered(p); // combat slice 1b: a stored blow is thrown now; the marker itself is never an attack
                continue;
            }
            State st = STATES.get(p.attacker().getUUID());
            if (st != null && st.pending == p) {
                st.pending = null;
                if (!(p.attacker() instanceof ServerPlayer)) {
                    STATES.remove(p.attacker().getUUID()); // a mob keeps no state between strikes
                }
            }
            if (p.cancelled() == null) {
                PostureTracker.onLanded(p); // combat slice: the blow reached its contact tick, hit or miss: the weapon is where it ends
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

    private static final List<LivingEntity> TRADERS = new ArrayList<>(2);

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
        LivingEntity attacker = p.attacker();
        LivingEntity target = p.target();
        if (p.cancelled() != null) {
            // cancelled during the wind-up (the event was posted and the clip cut then): no attack and no landing signal, whatever the
            // reason (a miss follow-through after a stun would draw a swing over the hitstun clip)
            return false;
        }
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
        // a mob: the goal's own rule (MeleeAttackGoal.canPerformAttack: within melee range and in line of sight)
        boolean inReach = attacker instanceof Mob mob
                ? mob.isWithinMeleeAttackRange(target) && mob.getSensing().hasLineOfSight(target)
                : ((ServerPlayer) attacker).canInteractWithEntity(target.getBoundingBox(), 1.0 + p.reachExtra()); // 1c: a lunge reaches farther
        if (!inReach) {
            miss(p, StrikeEvent.Reason.OUT_OF_REACH, true);
            return false;
        }
        if (!facing(attacker, target)) {
            miss(p, StrikeEvent.Reason.NOT_FACING, true);
            return false;
        }
        // the steer limit (design 15.3, card A): the target within the weapon's track_deg of the facing at the click; the camera
        // stays free, only the stored yaw counts
        if (p.trackDeg() > 0.0 && yawDelta(attacker, target, p.yaw()) > p.trackDeg()) {
            miss(p, StrikeEvent.Reason.OUT_OF_TRACK, true);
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
        return yawDelta(attacker, target, attacker.getYRot()) <= FACING_DEGREES;
    }

    /** Degrees (0..180) between {@code yaw} and the direction from the attacker to the target, horizontal; 0 when they share a spot. */
    public static double yawDelta(Entity attacker, Entity target, float yaw) {
        double dx = target.getX() - attacker.getX();
        double dz = target.getZ() - attacker.getZ();
        if (dx * dx + dz * dz < 1.0E-7) {
            return 0.0;
        }
        float toTarget = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
        return Math.abs(Mth.wrapDegrees(toTarget - yaw));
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
        if (!(p.attacker() instanceof ServerPlayer attacker)) {
            attackMob(p);
            return;
        }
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

    /**
     * A mob's blow (lq-344 S4): its own {@code doHurtTarget}, or the landing the goal gave {@link CastleStrikes#windUp}. Mobs have no
     * charge, crit, sprint, sweep or smash: the variant is plain, or guard_break when the blow disabled a shield.
     */
    private static void attackMob(PendingStrike p) {
        LivingEntity attacker = p.attacker();
        LivingEntity target = p.target();
        try {
            boolean guard = guardBreak(attacker, target);
            if (p.landing() != null) {
                p.landing().land((Mob) attacker, target);
            } else {
                ((Mob) attacker).doHurtTarget(target);
            }
            int variant = guard && target.isAlive() && !target.isBlocking() ? StrikeVariant.GUARD_BREAK : StrikeVariant.PLAIN;
            AnimSignals.send(attacker, STRIKE_LAND, AnimSignalWiring.ONE_SHOT_TICKS, StrikeVariant.arg(variant, p.side()));
        } catch (RuntimeException e) {
            LOG.error("Castle Lib: the strike of mob {} threw", attacker, e);
        }
    }

    /** The target is blocking and the striker's main-hand item can disable its shield (NeoForge's {@code ItemStack.canDisableShield}). */
    private static boolean guardBreak(LivingEntity attacker, LivingEntity target) {
        return target.isBlocking() && attacker.getMainHandItem().canDisableShield(target.getUseItem(), target, attacker);
    }

    // ------------------------------------------------------------------ mobs (lq-344 S4)

    /** Per mob: the side its next strike carries (weak: a mob that is gone takes its entry with it). Server thread only. */
    private static final java.util.Map<LivingEntity, Integer> MOB_SIDES = new java.util.WeakHashMap<>();

    /** True while the mob has a strike queued (loading, or cancelled and waiting for its due tick). */
    public static boolean busy(LivingEntity mob) {
        return !STATES.isEmpty() && pendingOf(mob) != null;
    }

    /**
     * Queues a mob's blow: the {@code strike} signal to the trackers now, the blow {@code spec.windup()} ticks later through the
     * landing checks of a player's strike (alive, same item, target there, reach by the goal's own rule, facing, the steer limit,
     * {@link StrikeEvent.Land}). Returns true when the library has taken the blow (queued, or {@link StrikeEvent.Start} cancelled it),
     * false when the caller should strike at once: the mode is not {@code players_and_mobs}, the mob or the target is not on a
     * server level, the mob is stunned or staggered (its blow is vanilla's and Poise cancels it), a strike is already queued,
     * or the length came to 0.
     */
    static boolean windUpMob(Mob mob, LivingEntity target, MobStrikes.Spec spec, CastleStrikes.Landing landing) {
        if (StrikeConfig.mode() != StrikeConfig.Mode.PLAYERS_AND_MOBS || !(mob.level() instanceof ServerLevel level)
                || target.level() != level || busy(mob) || Poise.isStunned(mob) || Poise.isStaggered(mob)) {
            return false;
        }
        // PROVISIONAL(combat-axe-vanilla): a mob holding an instant_strike item (the axes) hits at once, as in vanilla.
        if (mob.getMainHandItem().is(INSTANT_ITEMS)) {
            return false;
        }
        int windup = Math.min(spec.windup(), MAX_WINDUP);
        if (windup <= 0) {
            return false;
        }
        StrikeEvent.Start start = new StrikeEvent.Start(mob, target, mob.getMainHandItem(), windup);
        NeoForge.EVENT_BUS.post(start);
        if (start.isCanceled()) {
            return true; // refused: no blow (the goal's cooldown is spent as for a blow)
        }
        windup = Math.min(start.getWindup(), MAX_WINDUP);
        if (windup <= 0) {
            return false;
        }
        int side = MOB_SIDES.getOrDefault(mob, 0);
        MOB_SIDES.put(mob, side ^ 1);
        int variant = guardBreak(mob, target) ? StrikeVariant.GUARD_BREAK : StrikeVariant.PLAIN;
        PendingStrike p = new PendingStrike(mob, target, level, mob.getMainHandItem().copy(), 0, side, level.getGameTime() + windup, variant,
                mob.getYRot(), spec.trackDeg(), Math.min(spec.delivery(), windup), spec.hold());
        p.landing(landing);
        STATES.computeIfAbsent(mob.getUUID(), k -> new State()).pending = p;
        CombatClock.schedule(p);
        AnimSignals.sendToTrackers(mob, STRIKE, windup, StrikeVariant.arg(variant, side));
        return true;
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
        PostureTracker.reset();
        MOB_SIDES.clear();
        CombatClock.clear();
        landing = null;
    }

    /** Startup check: was the wrap applied? One log line, either way. A wrap that did not apply means no strike ever queues. */
    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        if (!wrapApplied()) {
            LOG.warn("Castle Lib: the strike wind-up wrap did not apply to the interact handler; strikes are off (fail closed)");
        }
        if (!hasMethod("net.minecraft.world.entity.ai.behavior.MeleeAttack", "castlelib$brainWrap")) {
            LOG.warn("Castle Lib: the mob wind-up wrap did not apply to the brain's MeleeAttack behaviour; piglins strike at once (fail closed)");
        }
    }

    /** True when the named class carries a method whose name contains {@code fragment} (a merged mixin handler). */
    public static boolean hasMethod(String className, String fragment) {
        try {
            for (java.lang.reflect.Method m : Class.forName(className).getDeclaredMethods()) {
                if (m.getName().contains(fragment)) {
                    return true;
                }
            }
        } catch (ReflectiveOperationException | LinkageError e) {
            LOG.warn("Castle Lib: could not inspect {}: {}", className, e.toString());
        }
        return false;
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
