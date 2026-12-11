package dev.movingcastle.castlelib.combat.posture;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.anim.AnimSignalWiring;
import dev.movingcastle.castlelib.api.anim.AnimSignals;
import dev.movingcastle.castlelib.combat.moveset.Moveset;
import dev.movingcastle.castlelib.combat.moveset.Movesets;
import dev.movingcastle.castlelib.combat.strike.PendingStrike;
import dev.movingcastle.castlelib.combat.strike.Strikes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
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

    /** What a click with no movement throws: the blow, its table row and the ticks to hit from where the weapon is now. */
    public record Plan(String blowName, Moveset.Blow blow, Posture from, int ticks) {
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

    /**
     * Ticks a buffered blow waits after contact (sub-part 1b reads it): the moveset's {@code chain_after} when it has one, else the
     * arc rule of the mace by the last blow's start and end and the next blow's end (a listed triple reverses, every other
     * continues), else the recovery.
     */
    public static int chainTicks(Moveset.Postures data, Posture lastStart, Posture lastEnd, Posture nextEnd) {
        if (data.chainAfter() >= 0) {
            return data.chainAfter();
        }
        if (data.arc().isPresent()) {
            Moveset.Arc arc = data.arc().get();
            for (List<Posture> triple : arc.reverses()) {
                if (triple.size() == 3 && triple.get(0) == lastStart && triple.get(1) == lastEnd && triple.get(2) == nextEnd) {
                    return arc.reverseTicks();
                }
            }
            return arc.continueTicks();
        }
        return data.recoverAfter();
    }

    // ------------------------------------------------------------------ the click

    /**
     * The no-movement blow a click throws now, from where the weapon is now (the guard is looked at fresh), or null when the item
     * is not a posture weapon or its data names no blow for this posture (the caller then keeps the length rule). Starts tracking
     * the player. Sub-part 1c adds the movement.
     */
    public static Plan plan(ServerPlayer player, ItemStack stack, long now) {
        Moveset.Postures data = dataOf(stack);
        if (data == null) {
            return null;
        }
        State st = track(player, data);
        refresh(st, now, true);
        String name = data.noMovement().get(st.posture);
        Moveset.Blow blow = name == null ? null : data.blows().get(name);
        if (blow == null) {
            return null;
        }
        int ticks = st.posture == Posture.CARRY && blow.carry() > 0 ? blow.carry() : blow.raised();
        return new Plan(name, blow, st.posture, ticks);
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
        st.posture = p.postureEnd();
        st.guardUntil = now + data.guard().hold();
        st.recoverUntil = now + data.recoverAfter();
        st.chainFrom = now + chainTicks(data, st.lastStart, st.lastEnd, st.lastEnd);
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
     * A hostile mob ({@code Enemy}, alive) within {@code range} blocks (centre to centre) and within {@code cone} degrees either
     * side of the player's facing (the landing's own yaw test, {@code Strikes.yawDelta}).
     */
    public static boolean hostileInCone(ServerPlayer player, Moveset.Guard g) {
        AABB box = player.getBoundingBox().inflate(g.range());
        for (Mob m : player.level().getEntitiesOfClass(Mob.class, box, e -> e instanceof Enemy && e.isAlive())) {
            if (player.distanceTo(m) <= g.range() && Strikes.yawDelta(player, m, player.getYRot()) <= g.coneDeg()) {
                return true;
            }
        }
        return false;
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
        stop();
    }
}
