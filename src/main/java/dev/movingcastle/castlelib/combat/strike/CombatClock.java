package dev.movingcastle.castlelib.combat.strike;

import java.util.ArrayList;
import java.util.List;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The shared on-demand clock (design castle-lib-strike-windup section 9): a ring of 32 tick-indexed buckets; the tick
 * listener is registered on the game bus only while something is queued and unregisters the moment the queue is empty (no
 * grace: the pattern of {@code Poise.StaggerClock}, which is not merged into this, see the S3a notes). Due strikes land at
 * {@link ServerTickEvent.Pre}, before entities tick. A wind-up is at most 31 ticks, so two live strikes never share a bucket
 * by accident: a bucket holds exactly the strikes due on one tick. Server main thread only.
 */
public final class CombatClock {
    /** Buckets in the ring (a power of two above the longest wind-up, 31). */
    public static final int BUCKETS = 32;

    @SuppressWarnings("unchecked")
    private static final List<PendingStrike>[] RING = new List[BUCKETS];
    private static int count;
    private static long last = Long.MIN_VALUE;
    private static Listener listener;

    private CombatClock() {
    }

    /** Queues a strike at its due tick and registers the tick listener if it was idle. */
    static void schedule(PendingStrike p) {
        int i = (int) Math.floorMod(p.due(), (long) BUCKETS);
        List<PendingStrike> b = RING[i];
        if (b == null) {
            b = new ArrayList<>(2);
            RING[i] = b;
        }
        b.add(p);
        count++;
        if (listener == null) {
            listener = new Listener();
            NeoForge.EVENT_BUS.register(listener);
        }
    }

    /**
     * Lands every strike due at or before {@code now}: all of them are checked first, then all attacks run. Called by the
     * tick listener with the game time; tests call it with a chosen time.
     */
    public static void run(long now) {
        if (count == 0) {
            stop();
            return;
        }
        List<PendingStrike> due = null;
        // normally only the buckets since the last run (one); after a gap, a repeat of the same tick or a clock set back, all 32
        long from = last != Long.MIN_VALUE && now > last && now - last < BUCKETS ? last + 1 : now - BUCKETS + 1;
        for (long t = from; t <= now; t++) {
            List<PendingStrike> b = RING[(int) Math.floorMod(t, (long) BUCKETS)];
            if (b == null || b.isEmpty()) {
                continue;
            }
            for (int k = 0; k < b.size(); k++) {
                PendingStrike p = b.get(k);
                if (p.due() <= now) {
                    b.remove(k--);
                    count--;
                    if (due == null) {
                        due = new ArrayList<>(2);
                    }
                    due.add(p);
                }
            }
        }
        last = now;
        if (due != null) {
            Strikes.landAll(due);
        }
        if (count == 0) {
            stop();
        }
    }

    private static void stop() {
        if (listener != null) {
            NeoForge.EVENT_BUS.unregister(listener);
            listener = null;
        }
    }

    /** Strikes queued (tests). */
    public static int size() {
        return count;
    }

    /** Whether the tick listener is registered (tests: false when idle). */
    public static boolean listening() {
        return listener != null;
    }

    /** Drops everything and the listener (server stop, tests). */
    public static void clear() {
        for (int i = 0; i < BUCKETS; i++) {
            if (RING[i] != null) {
                RING[i].clear();
            }
        }
        count = 0;
        last = Long.MIN_VALUE;
        stop();
    }

    /** The tick listener, an instance so it can be registered and unregistered while work waits. */
    public static final class Listener {
        @SubscribeEvent
        public void onTick(ServerTickEvent.Pre event) {
            run(event.getServer().overworld().getGameTime());
        }
    }
}
