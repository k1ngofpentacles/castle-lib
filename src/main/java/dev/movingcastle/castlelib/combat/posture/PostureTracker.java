package dev.movingcastle.castlelib.combat.posture;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.anim.AnimSignalNet;
import dev.movingcastle.castlelib.anim.AnimSignalPayloads;
import dev.movingcastle.castlelib.anim.AnimSignalWiring;
import dev.movingcastle.castlelib.api.anim.AnimSignals;
import dev.movingcastle.castlelib.combat.moveset.Moveset;
import dev.movingcastle.castlelib.combat.moveset.Movesets;
import dev.movingcastle.castlelib.combat.strike.PendingStrike;
import dev.movingcastle.castlelib.combat.strike.Strikes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The server half of the posture of a slice weapon (combat slice 1a; design docs/design/combat-slice-sword-mace.md 3.1 to 3.3):
 * one small state per player who holds a weapon whose moveset carries a {@code postures} block (swords, the mace), and nobody
 * else: a player with no posture weapon has no entry and costs nothing.
 *
 * <p><b>State.</b> {@code posture} (carry, high, low, point), {@code guardUntil}, {@code recoverUntil}, {@code chainFrom}
 * (ticks of the player's level). The guard is up while a hostile mob is within the moveset's range and cone (the last look found
 * one) or until {@code guardUntil}, which every landed blow sets to its contact tick plus the moveset's guard hold; while it is
 * up the weapon is raised (a carried weapon rises to {@code high}); when it is not, the weapon is carried. The state is exact
 * whenever it is read through {@link #update}; the look for a hostile happens at a click (fresh) and on the clock below.
 *
 * <p><b>Clock.</b> One tick listener, registered while some player holds a posture weapon and removed when none does (the
 * pattern of {@code ThreatSet}); it acts once per the moveset's {@code guard.scan_ticks} (10, the 2 Hz of the physiology
 * threat read), looks for a hostile in range and cone for each such player, and sends the posture signal when it changed.
 *
 * <p><b>Signal.</b> {@link AnimSignalWiring#POSTURE}: a hold to the player and its trackers when the posture changes, arg =
 * {@link Posture#ordinal()}. Nothing draws it yet. Server thread only; nothing here is saved.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class PostureTracker {
    /** The longest a posture hold is announced for (the signal's {@code max_ticks}); a live watcher keeps the last posture regardless. */
    private static final int SIGNAL_TICKS = 200;

    /**
     * What a click throws: the blow, its table row and the ticks to hit from where the weapon is now. {@code predicted}: the ticks the
     * attacker's own client predicted for this click (from the posture it last heard and the movement it claimed); when it differs from
     * {@code ticks} the server tells that client the real length (decisions.md:1070). {@code reach}: the extra reach on the landing (a lunge).
     */
    public record Plan(String blowName, Moveset.Blow blow, Posture from, int ticks, int predicted, double reach) {
        public Plan withPredicted(int ticks) {
            return new Plan(blowName, blow, from, this.ticks, ticks, reach);
        }
    }

    /** What {@link #onClick} decided: not a posture click (the caller keeps its own path), start now, or buffer for {@code startAt}. */
    public enum Kind { NONE, START, BUFFER }

    /**
     * The decision of {@link #onClick}: for START the plan to throw now; for BUFFER the tick the stored blow is thrown, its table blow,
     * the movement the server validated at the click and the ticks the attacker's client predicted for it.
     */
    public record Decision(Kind kind, Plan plan, long startAt, String blowName, StrikeMovement.Move move, int predicted) {
        public static final Decision NONE = new Decision(Kind.NONE, null, 0L, null, StrikeMovement.Move.STANDING, 0);
    }

    /**
     * The one buffered blow (combat slice 1b): the click's target, the tick of the click, the tick it is thrown, and its marker in the
     * clock. 1c: the movement validated at the click (read at the click, not at the throw) and the ticks the client predicted.
     */
    public record Buffer(LivingEntity target, long click, long startAt, String blowName, PendingStrike marker, StrikeMovement.Move move, int predicted) {
    }

    private static final class State {
        ServerPlayer player;
        Moveset.Postures data;
        boolean tracked;
        Posture posture = Posture.CARRY;
        Posture sent = Posture.CARRY;
        boolean hostile;
        long guardUntil = Long.MIN_VALUE;
        long recoverUntil = Long.MIN_VALUE;
        long chainFrom = Long.MIN_VALUE;
        Posture lastStart = Posture.CARRY;
        Posture lastEnd = Posture.CARRY;
        String lastBlow;
        long lastContact = Long.MIN_VALUE;
        Buffer buffer;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static Clock clock;
    private static long nextScan = Long.MIN_VALUE;

    private PostureTracker() {
    }

    // ------------------------------------------------------------------ data

    /** The posture block of the stack's moveset, or null (not a posture weapon). */
    public static Moveset.Postures dataOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        Optional<Moveset> m = Movesets.forItem(stack);
        return m.isPresent() ? m.get().postures().orElse(null) : null;
    }

    // ------------------------------------------------------------------ the click

    /**
     * The no-movement blow a click throws now, from where the weapon is now (the guard is looked at fresh), or null when the item
     * is not a posture weapon or its data names no blow for this posture (the caller then keeps the length rule). Starts tracking
     * the player. Sub-part 1c adds the movement.
     */
    public static Plan plan(ServerPlayer player, ItemStack stack, long now) {
        return plan(player, stack, now, StrikeMovement.Move.STANDING, StrikeMovement.Move.STANDING, null);
    }

    /**
     * The blow {@code move} (validated) throws from where the weapon is now (combat slice 1c). {@code claimed} is the movement as the
     * client sent it and {@code clientFrom} the posture that client predicts from (null: the posture last announced to it): they give
     * {@link Plan#predicted()}.
     */
    public static Plan plan(ServerPlayer player, ItemStack stack, long now, StrikeMovement.Move move, StrikeMovement.Move claimed, Posture clientFrom) {
        Moveset.Postures data = dataOf(stack);
        if (data == null) {
            return null;
        }
        State st = track(player, data);
        Posture announced = st.sent;
        refresh(st, now, true);
        String name = PostureChain.blowFor(data, st.posture, move);
        Moveset.Blow blow = name == null ? null : data.blows().get(name);
        if (blow == null) {
            return null;
        }
        int ticks = PostureChain.ticks(blow, st.posture);
        Posture pf = clientFrom != null ? clientFrom : announced;
        String pn = PostureChain.blowFor(data, pf, claimed);
        Moveset.Blow pb = pn == null ? null : data.blows().get(pn);
        int predicted = pb == null ? ticks : PostureChain.ticks(pb, pf);
        return new Plan(name, blow, st.posture, ticks, predicted, PostureChain.reachOf(data, name));
    }

    /**
     * What a click on a living target does for a posture weapon (combat slice 1b; design 3.4). {@code pending} is the player's
     * loading posture blow (not cancelled), or null. A click while a blow is pending, or while the last one still recovers, is stored
     * to be thrown at {@link PostureChain#startAt}; a click once the recovery is over (or when nothing preceded) starts at once.
     * NONE: not a posture weapon, or the table names no next blow (the caller refuses a click that has a pending blow, else keeps its
     * own path).
     */
    public static Decision onClick(ServerPlayer player, ItemStack stack, long now, PendingStrike pending) {
        return onClick(player, stack, now, pending, StrikeMovement.Claim.NONE);
    }

    /**
     * {@link #onClick(ServerPlayer, ItemStack, long, PendingStrike)} with the movement the client claimed at the click (combat slice
     * 1c): the server validates it ({@link StrikeMovement#validate}) and reads the blow of that movement, from the posture the first
     * blow ends in for a stored one.
     */
    public static Decision onClick(ServerPlayer player, ItemStack stack, long now, PendingStrike pending, StrikeMovement.Claim claim) {
        Moveset.Postures data = dataOf(stack);
        if (data == null) {
            return Decision.NONE;
        }
        State st = track(player, data);
        StrikeMovement.Move move = StrikeMovement.validate(player, claim);
        StrikeMovement.Move claimed = StrikeMovement.claimed(claim);
        Posture from;
        long contact;
        String lastBlow;
        if (pending != null) {
            if (pending.postureBlow() == null) {
                return Decision.NONE;
            }
            from = pending.postureEnd();
            contact = pending.due();
            lastBlow = pending.postureBlow();
        } else if (now < st.recoverUntil && st.lastBlow != null) {
            from = st.lastEnd;
            contact = st.lastContact;
            lastBlow = st.lastBlow;
        } else {
            Plan plan = plan(player, stack, now, move, claimed, null);
            return plan == null ? Decision.NONE : new Decision(Kind.START, plan, now, plan.blowName(), move, plan.predicted());
        }
        String next = PostureChain.blowFor(data, from, move);
        if (next == null || !data.blows().containsKey(next)) {
            return Decision.NONE;
        }
        long startAt = PostureChain.startAt(data, now, contact, lastBlow, next);
        if (startAt <= now) {
            Plan plan = plan(player, stack, now, move, claimed, from);
            return plan == null ? Decision.NONE : new Decision(Kind.START, plan, now, plan.blowName(), move, plan.predicted());
        }
        String predictedName = PostureChain.blowFor(data, from, claimed);
        Moveset.Blow predictedBlow = predictedName == null ? null : data.blows().get(predictedName);
        int predicted = predictedBlow == null ? PostureChain.ticks(data.blows().get(next), from) : PostureChain.ticks(predictedBlow, from);
        return new Decision(Kind.BUFFER, null, startAt, next, move, predicted);
    }

    /** Stores the one buffered blow for {@code player} (a later click replaces it: the earlier marker is simply no longer the buffer's). */
    public static void buffer(ServerPlayer player, LivingEntity target, long now, Decision d, PendingStrike marker) {
        State st = STATES.get(player.getUUID());
        if (st != null) {
            st.buffer = new Buffer(target, now, d.startAt(), d.blowName(), marker, d.move(), d.predicted());
        }
    }

    /** The buffered blow, or null. */
    public static Buffer bufferOf(ServerPlayer player) {
        State st = STATES.get(player.getUUID());
        return st == null ? null : st.buffer;
    }

    /** Takes the buffer when {@code marker} is still its marker (a replaced or cleared buffer has none): null otherwise. */
    public static Buffer take(ServerPlayer player, PendingStrike marker) {
        State st = STATES.get(player.getUUID());
        if (st == null || st.buffer == null || st.buffer.marker() != marker) {
            return null;
        }
        Buffer b = st.buffer;
        st.buffer = null;
        return b;
    }

    /**
     * Drops the buffered blow of {@code entity} (a player; anyone else has none) and tells its client. True when there was one. Called
     * when the owner is stunned, staggered, knocked back or dodges, when its first blow is cancelled, and when its item changes.
     */
    public static boolean clearBuffer(LivingEntity entity) {
        if (STATES.isEmpty() || !(entity instanceof ServerPlayer player)) {
            return false;
        }
        State st = STATES.get(player.getUUID());
        if (st == null || st.buffer == null) {
            return false;
        }
        st.buffer = null;
        notifyCleared(player);
        return true;
    }

    /** Tells the player's client its buffered blow is gone (so it does not predict the chained blow). */
    public static void notifyCleared(ServerPlayer player) {
        AnimSignalNet.sendToPlayer(player, new AnimSignalPayloads.StrikeBufferClearedPayload());
    }

    /** A blow of {@code p} (a posture blow, not cancelled) reached its contact tick: the weapon is where the blow ends. */
    public static void onLanded(PendingStrike p) {
        if (p.postureEnd() == null || !(p.attacker() instanceof ServerPlayer player) || !player.isAlive()) {
            return;
        }
        Moveset.Postures data = dataOf(player.getMainHandItem());
        if (data == null || !ItemStack.isSameItem(player.getMainHandItem(), p.stack())) {
            return;
        }
        State st = track(player, data);
        long now = p.due();
        st.lastStart = p.postureFrom();
        st.lastEnd = p.postureEnd();
        st.lastBlow = p.postureBlow();
        st.lastContact = now;
        st.posture = p.postureEnd();
        st.guardUntil = now + data.guard().hold();
        st.recoverUntil = now + data.recoverAfter();
        // the chain tick: of the blow stored for it, else of the blow a click with no movement would throw next
        String next = st.buffer != null ? st.buffer.blowName() : PostureChain.noMovementBlow(data, st.lastEnd);
        st.chainFrom = now + PostureChain.chainTicks(data, st.lastBlow, next);
        announce(st);
    }

    /**
     * The falling blow and the mace smash (an instant blow, landed at the click) count as a blow (decisions.md:1061, slice page row 9):
     * the guard is held to {@code now} plus the moveset's hold and the weapon ends low. They set no recovery and no chain tick.
     */
    public static void onInstant(ServerPlayer player, ItemStack stack, long now) {
        Moveset.Postures data = dataOf(stack);
        if (data == null) {
            return;
        }
        State st = track(player, data);
        st.posture = Posture.LOW;
        st.guardUntil = now + data.guard().hold();
        announce(st);
    }

    // ------------------------------------------------------------------ reads (and tests)

    /**
     * Brings the player's posture to {@code now} (the guard sinks when {@code guardUntil} has passed and nothing hostile stands in
     * the cone) and returns it; {@code scan} looks for a hostile first. Carry for a player the tracker does not know.
     */
    public static Posture update(ServerPlayer player, long now, boolean scan) {
        State st = STATES.get(player.getUUID());
        if (st == null || st.data == null) {
            return Posture.CARRY;
        }
        st.player = player;
        refresh(st, now, scan);
        return st.posture;
    }

    /** The last known posture, without bringing it to a time (carry when unknown). */
    public static Posture posture(ServerPlayer player) {
        State st = STATES.get(player.getUUID());
        return st == null ? Posture.CARRY : st.posture;
    }

    public static long guardUntil(ServerPlayer player) {
        State st = STATES.get(player.getUUID());
        return st == null ? Long.MIN_VALUE : st.guardUntil;
    }

    public static long recoverUntil(ServerPlayer player) {
        State st = STATES.get(player.getUUID());
        return st == null ? Long.MIN_VALUE : st.recoverUntil;
    }

    public static long chainFrom(ServerPlayer player) {
        State st = STATES.get(player.getUUID());
        return st == null ? Long.MIN_VALUE : st.chainFrom;
    }

    /** Players the clock acts for (tests: 0 when nobody holds a posture weapon). */
    public static int trackedCount() {
        int n = 0;
        for (State st : STATES.values()) {
            if (st.tracked) {
                n++;
            }
        }
        return n;
    }

    /** Whether the tick listener is registered (tests: false when idle). */
    public static boolean listening() {
        return clock != null;
    }

    // ------------------------------------------------------------------ internals

    private static State track(ServerPlayer player, Moveset.Postures data) {
        State st = STATES.computeIfAbsent(player.getUUID(), k -> new State());
        st.player = player;
        st.data = data;
        if (!st.tracked) {
            st.tracked = true;
            if (clock == null) {
                clock = new Clock();
                NeoForge.EVENT_BUS.register(clock);
            }
        }
        return st;
    }

    /** Looks for a hostile (when {@code scan}), then settles the posture to {@code now} and tells the watchers if it changed. */
    private static void refresh(State st, long now, boolean scan) {
        Moveset.Guard g = st.data.guard();
        if (scan) {
            st.hostile = hostileInCone(st.player, g);
        }
        boolean up = st.hostile || now < st.guardUntil;
        if (!up) {
            st.posture = Posture.CARRY;
        } else if (st.posture == Posture.CARRY) {
            st.posture = Posture.HIGH;
        }
        announce(st);
    }

    private static void announce(State st) {
        if (st.sent != st.posture) {
            st.sent = st.posture;
            AnimSignals.hold(st.player, AnimSignalWiring.POSTURE, SIGNAL_TICKS, st.posture.ordinal());
        }
    }

    /**
     * A hostile mob within {@code range} blocks (centre to centre) and within {@code cone} degrees either side of the player's facing
     * (the landing's own yaw test, {@code Strikes.yawDelta}): an alive {@code Enemy}, or a {@code NeutralMob} that is angry at this
     * player now (its target is the player, or its persistent anger is) (decisions.md:1062, slice page row 10).
     */
    public static boolean hostileInCone(ServerPlayer player, Moveset.Guard g) {
        AABB box = player.getBoundingBox().inflate(g.range());
        for (Mob m : player.level().getEntitiesOfClass(Mob.class, box, e -> e.isAlive() && (e instanceof Enemy || angryAt(e, player)))) {
            if (player.distanceTo(m) <= g.range() && Strikes.yawDelta(player, m, player.getYRot()) <= g.coneDeg()) {
                return true;
            }
        }
        return false;
    }

    /** A neutral mob (a wolf, an enderman, an iron golem) that is angry at {@code player} now: its target, or its remembered anger. */
    private static boolean angryAt(Mob mob, ServerPlayer player) {
        return mob instanceof NeutralMob neutral && (mob.getTarget() == player || neutral.isAngryAt(player));
    }

    // ------------------------------------------------------------------ the clock

    /** The tick listener, an instance so it can be registered and unregistered while someone holds a posture weapon. */
    public static final class Clock {
        @SubscribeEvent
        public void onTick(ServerTickEvent.Post event) {
            MinecraftServer server = event.getServer();
            long tick = server.getTickCount();
            if (tick < nextScan && nextScan - tick <= 100) {
                return;
            }
            int period = 100;
            int live = 0;
            Iterator<Map.Entry<UUID, State>> it = STATES.entrySet().iterator();
            while (it.hasNext()) {
                State st = it.next().getValue();
                if (!st.tracked) {
                    continue;
                }
                ServerPlayer p = st.player;
                if (p.isRemoved()) {
                    ServerPlayer again = server.getPlayerList().getPlayer(p.getUUID());
                    if (again == null) {
                        it.remove();
                        continue;
                    }
                    st.player = again;
                    p = again;
                }
                live++;
                period = Math.min(period, st.data.guard().scanTicks());
                if (p.isAlive()) {
                    refresh(st, p.level().getGameTime(), true);
                }
            }
            nextScan = tick + period;
            if (live == 0) {
                stop();
            }
        }
    }

    private static void stop() {
        if (clock != null) {
            NeoForge.EVENT_BUS.unregister(clock);
            clock = null;
        }
        nextScan = Long.MIN_VALUE;
    }

    // ------------------------------------------------------------------ lifecycle

    /** The main hand changed to another item: the weapon starts carried; a posture weapon is tracked, anything else is let go. */
    @SubscribeEvent
    public static void onEquipment(LivingEquipmentChangeEvent event) {
        if (event.getSlot() != EquipmentSlot.MAINHAND || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (ItemStack.isSameItem(event.getFrom(), event.getTo())) {
            return; // durability, count or a component changed: the same weapon
        }
        State st = STATES.get(player.getUUID());
        if (st != null) {
            st.posture = Posture.CARRY;
            st.hostile = false;
            st.guardUntil = Long.MIN_VALUE;
            st.recoverUntil = Long.MIN_VALUE;
            st.chainFrom = Long.MIN_VALUE;
            st.player = player;
            clearBuffer(player);
            announce(st);
        }
        Moveset.Postures data = dataOf(event.getTo());
        if (data != null) {
            track(player, data);
        } else if (st != null) {
            STATES.remove(player.getUUID());
            if (trackedCount() == 0) {
                stop();
            }
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Moveset.Postures data = dataOf(player.getMainHandItem());
            if (data != null) {
                track(player, data);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            StrikeMovement.forget(player);
        }
        if (STATES.remove(event.getEntity().getUUID()) != null && trackedCount() == 0) {
            stop();
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        reset();
    }

    /** Forgets every state and stops the clock (server stop, tests). */
    public static void reset() {
        STATES.clear();
        StrikeMovement.reset();
        stop();
    }
}
