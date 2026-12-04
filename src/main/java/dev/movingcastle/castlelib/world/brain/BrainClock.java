package dev.movingcastle.castlelib.world.brain;

import java.util.ArrayDeque;
import java.util.Arrays;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The two allowances (user W7): an everyday allowance and an events allowance, each given 0.05 ms per server tick, and a
 * whole-server cap of 2 ms per rolling second over both. Work is queued by {@link WorkClass}; the table
 * {@code world_brain/work_classes} binds each class to an allowance, and the classes bound to one allowance share its box.
 * Work is resumable: a {@link WorkItem} that is not done goes to the back of its class queue. A hard stop when the box is spent
 * (at most one item over), leftovers wait for the next tick. Each class also has a due-time queue (work that runs at or after a
 * given server tick). The tick listener is on the bus only while a queue holds work (the BodyClock pattern), so an idle brain
 * costs nothing per tick.
 */
public final class BrainClock {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib/worldbrain");

    /** Per allowance, per tick (nanoseconds). */
    public static final long BOX_NANOS = 50_000L;
    /** Both allowances together over a rolling second of 20 ticks (nanoseconds). */
    public static final long SERVER_NANOS_PER_SECOND = 2_000_000L;
    private static final int WINDOW = 20;
    private static final int RING = 512;
    /** PROVISIONAL(wb-22): running average of item cost per class, exponential with alpha 1/2^AVG_SHIFT (1/8), seeded from the first item. */
    private static final int AVG_SHIFT = 3;
    private static final long[] AVG_NANOS = new long[WorkClass.values().length];
    /** Longest item run in the last tick per allowance, and items run that tick (read-only, for the clock test). */
    private static final long[] TICK_MAX_ITEM = new long[2];
    private static final int[] TICK_ITEMS = new int[2];
    private static final long[] TICK_SPENT = new long[2];
    private static final long[] TICK_BUDGET = new long[2];

    /** Last working tick of an allowance: nanoseconds spent, the box it had, items run and the longest item (clock test). */
    public record LastTick(long serverTick, long spent, long budget, int items, long longestItem) {
    }

    private static final long[] TICK_SERIAL = {-1L, -1L};

    public static LastTick lastTick(Allowance a) {
        int i = a.ordinal();
        return new LastTick(TICK_SERIAL[i], TICK_SPENT[i], TICK_BUDGET[i], TICK_ITEMS[i], TICK_MAX_ITEM[i]);
    }

    /** A small piece of work. {@code run} returns true when finished, false to be resumed on a later tick. */
    public interface WorkItem {
        boolean run();
    }

    public enum Allowance {
        EVERYDAY, EVENTS
    }

    /** Work that is not due yet (a window between two stages): costs nothing until its server tick. */
    private record Delayed(long due, long seq, WorkItem item) {
    }

    private static long delayedSeq;

    /** One work class's queue: ready items, and items waiting for their due tick. */
    private static final class Queue {
        final ArrayDeque<WorkItem> items = new ArrayDeque<>();
        final java.util.PriorityQueue<Delayed> delayed = new java.util.PriorityQueue<>(
                java.util.Comparator.comparingLong(Delayed::due).thenComparingLong(Delayed::seq));
    }

    /** One allowance's use statistics. */
    private static final class Stats {
        final long[] ring = new long[RING];
        int ringCount;
        long ticksWorked;
        long totalNanos;
        long maxNanos;
        long itemsRun;
    }

    private static WorkClass[] classesOf(Allowance a) {
        WorkClass[] all = WorkClass.values();
        WorkClass[] out = new WorkClass[all.length];
        int n = 0;
        for (WorkClass c : all) {
            if (c.allowance() == a) {
                out[n++] = c;
            }
        }
        return Arrays.copyOf(out, n);
    }

    private static final Queue[] QUEUES = new Queue[WorkClass.values().length];
    private static final Stats[] STATS = {new Stats(), new Stats()};
    private static final long[] WINDOW_SPENT = new long[WINDOW];
    private static BrainClock instance;

    static {
        for (int i = 0; i < QUEUES.length; i++) {
            QUEUES[i] = new Queue();
        }
    }

    private BrainClock() {
    }

    private static void ensureListening() {
        if (instance == null) {
            instance = new BrainClock();
            NeoForge.EVENT_BUS.register(instance);
        }
    }

    /** Adds work to a class queue and puts the tick listener on the bus if it was not. */
    public static void submit(WorkClass which, WorkItem item) {
        QUEUES[which.ordinal()].items.addLast(item);
        ensureListening();
    }

    /** Adds work that becomes runnable at the given server tick (a window between event stages). */
    public static void submitAt(WorkClass which, long dueServerTick, WorkItem item) {
        QUEUES[which.ordinal()].delayed.add(new Delayed(dueServerTick, delayedSeq++, item));
        ensureListening();
    }

    /** Takes a waiting item out of its class queue (a carcass dropped before its end is due); stops the listener when all is empty. */
    public static void cancel(WorkClass which, WorkItem item) {
        Queue q = QUEUES[which.ordinal()];
        q.items.remove(item);
        q.delayed.removeIf(d -> d.item() == item);
        if (instance != null && allEmpty()) {
            stopListening();
        }
    }

    /** Work waiting in the class queue, due or not. */
    public static int pending(WorkClass which) {
        Queue q = QUEUES[which.ordinal()];
        return q.items.size() + q.delayed.size();
    }

    /** Work in the class queue that is due now (not the due-time items still waiting for their tick). */
    public static int ready(WorkClass which) {
        return QUEUES[which.ordinal()].items.size();
    }

    /** Work waiting in every class bound to the allowance, due or not. */
    public static int pending(Allowance which) {
        int n = 0;
        for (WorkClass c : WorkClass.values()) {
            if (c.allowance() == which) {
                n += pending(c);
            }
        }
        return n;
    }

    /** Whether the tick listener is registered (tests: false when every queue is empty). */
    public static boolean listening() {
        return instance != null;
    }

    private static void stopListening() {
        if (instance != null) {
            NeoForge.EVENT_BUS.unregister(instance);
            instance = null;
        }
    }

    /** Use of one allowance since the last reset: ticks it worked, items run, mean and p99 nanoseconds per working tick, max. */
    public record Use(long ticks, long items, long meanNanos, long p99Nanos, long maxNanos) {
    }

    public static Use use(Allowance which) {
        Stats q = STATS[which.ordinal()];
        long mean = q.ticksWorked == 0 ? 0 : q.totalNanos / q.ticksWorked;
        long p99 = 0;
        if (q.ringCount > 0) {
            long[] copy = Arrays.copyOf(q.ring, Math.min(q.ringCount, RING));
            Arrays.sort(copy);
            p99 = copy[Math.min(copy.length - 1, (int) Math.ceil(copy.length * 0.99) - 1)];
        }
        return new Use(q.ticksWorked, q.itemsRun, mean, p99, q.maxNanos);
    }

    /** Longest single work item run per work class since the last reset (read-only timing for the bench; part 1e). */
    private static final long[] ITEM_MAX = new long[WorkClass.values().length];

    public static long maxItemNanos(WorkClass c) {
        return ITEM_MAX[c.ordinal()];
    }

    // ---- per-stage timing (part 1f; read-only, off unless a test or the bench turns it on) ----

    /** The stages inside an event's work items that are timed on their own. */
    public enum Stage {
        CAST_COLLECT, CAST_CHECK, CAST_FINISH, ACT_MEMBER, ACT_PREP, PATH_REQUEST
    }

    /** What one stage cost: samples, mean, p99 over the last 512 samples, and the longest. */
    public record StageUse(long count, long meanNanos, long p99Nanos, long maxNanos) {
    }

    private static final int STAGE_RING = 512;
    private static volatile boolean stageTiming;
    private static final long[][] STAGE_SAMPLES = new long[Stage.values().length][STAGE_RING];
    private static final long[] STAGE_COUNT = new long[Stage.values().length];
    private static final long[] STAGE_TOTAL = new long[Stage.values().length];
    private static final long[] STAGE_MAX = new long[Stage.values().length];

    public static boolean stageTiming() {
        return stageTiming;
    }

    public static void setStageTiming(boolean on) {
        stageTiming = on;
    }

    /** Server thread only. Callers read {@link #stageTiming()} first so an untimed run does no clock reads. */
    public static void recordStage(Stage s, long nanos) {
        int i = s.ordinal();
        STAGE_SAMPLES[i][(int) (STAGE_COUNT[i] % STAGE_RING)] = nanos;
        STAGE_COUNT[i]++;
        STAGE_TOTAL[i] += nanos;
        if (nanos > STAGE_MAX[i]) {
            STAGE_MAX[i] = nanos;
        }
    }

    public static StageUse stageUse(Stage s) {
        int i = s.ordinal();
        long n = STAGE_COUNT[i];
        if (n == 0) {
            return new StageUse(0, 0, 0, 0);
        }
        long[] copy = Arrays.copyOf(STAGE_SAMPLES[i], (int) Math.min(n, STAGE_RING));
        Arrays.sort(copy);
        return new StageUse(n, STAGE_TOTAL[i] / n, copy[Math.min(copy.length - 1, (int) Math.ceil(copy.length * 0.99) - 1)], STAGE_MAX[i]);
    }

    /** Clears the statistics (tests and the bench). */
    public static void resetStats() {
        Arrays.fill(STAGE_COUNT, 0L);
        Arrays.fill(STAGE_TOTAL, 0L);
        Arrays.fill(STAGE_MAX, 0L);
        Arrays.fill(ITEM_MAX, 0L);
        for (Stats q : STATS) {
            q.ringCount = 0;
            q.ticksWorked = 0;
            q.totalNanos = 0;
            q.maxNanos = 0;
            q.itemsRun = 0;
        }
    }

    /** Drops all queued work and the listener. */
    public static void clear() {
        for (Queue q : QUEUES) {
            q.items.clear();
            q.delayed.clear();
        }
        Arrays.fill(WINDOW_SPENT, 0L);
        stopListening();
    }

    private static boolean allEmpty() {
        for (Queue q : QUEUES) {
            if (!q.items.isEmpty() || !q.delayed.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static boolean anyReady(Allowance a) {
        for (WorkClass c : WorkClass.values()) {
            if (c.allowance() == a && !QUEUES[c.ordinal()].items.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        long now = event.getServer().getTickCount();
        for (Queue q : QUEUES) {
            while (!q.delayed.isEmpty() && q.delayed.peek().due() <= now) {
                q.items.addLast(q.delayed.poll().item());
            }
        }
        int slot = (int) (now % WINDOW);
        WINDOW_SPENT[slot] = 0L;
        long inWindow = 0L;
        for (long s : WINDOW_SPENT) {
            inWindow += s;
        }
        for (Allowance a : Allowance.values()) {
            long remaining = SERVER_NANOS_PER_SECOND - inWindow;
            if (remaining <= 0 || !anyReady(a)) {
                continue;
            }
            Stats st = STATS[a.ordinal()];
            long budget = Math.min(BOX_NANOS, remaining);
            long t0 = System.nanoTime();
            long spent = 0L;
            WorkClass[] mine = classesOf(a); // read each working tick: the class-to-allowance table is data and can reload
            int n = mine.length;
            int start = (int) (now % n); // fair start: the scan begins one class later each tick
            boolean ranOne = false;
            int tickItems = 0;
            long tickLongest = 0L;
            for (int k = 0; k < n; k++) {
                WorkClass c = mine[(start + k) % n];
                Queue q = QUEUES[c.ordinal()];
                while (!q.items.isEmpty() && spent < budget) {
                    // predictive stop: skip an item the class's average cost says would pass the box (one item always runs)
                    if (ranOne && spent + AVG_NANOS[c.ordinal()] > budget) {
                        break;
                    }
                    ranOne = true;
                    long before = spent;
                    WorkItem item = q.items.pollFirst();
                    try {
                        if (!item.run()) {
                            q.items.addLast(item);
                        }
                    } catch (RuntimeException e) {
                        LOG.warn("World brain work item failed and was dropped", e);
                    }
                    st.itemsRun++;
                    spent = System.nanoTime() - t0;
                    long cost = spent - before;
                    tickItems++;
                    tickLongest = Math.max(tickLongest, cost);
                    if (cost > ITEM_MAX[c.ordinal()]) {
                        ITEM_MAX[c.ordinal()] = cost;
                    }
                    long avg = AVG_NANOS[c.ordinal()];
                    AVG_NANOS[c.ordinal()] = avg == 0 ? cost : avg + ((cost - avg) >> AVG_SHIFT);
                }
            }
            TICK_SERIAL[a.ordinal()] = now;
            TICK_SPENT[a.ordinal()] = spent;
            TICK_BUDGET[a.ordinal()] = budget;
            TICK_ITEMS[a.ordinal()] = tickItems;
            TICK_MAX_ITEM[a.ordinal()] = tickLongest;
            inWindow += spent;
            WINDOW_SPENT[slot] += spent;
            st.ring[(int) (st.ticksWorked % RING)] = spent;
            st.ringCount = (int) Math.min(RING, st.ticksWorked + 1);
            st.ticksWorked++;
            st.totalNanos += spent;
            st.maxNanos = Math.max(st.maxNanos, spent);
        }
        if (allEmpty()) {
            stopListening();
        }
    }

    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent event) {
        clear();
    }
}
