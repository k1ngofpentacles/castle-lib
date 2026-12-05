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
        /** lq-311 p2a4: copies of an item queued by {@link #submitAt}, so {@link #cancel} can mark it instead of searching. */
        final java.util.IdentityHashMap<WorkItem, Track> tracked = new java.util.IdentityHashMap<>();
        /** Cancelled items whose copies are still physically in the queues; each is skipped when it comes up. */
        final java.util.IdentityHashMap<WorkItem, Track> dead = new java.util.IdentityHashMap<>();
        int deadReady;
        int deadDelayed;

        int liveReady() {
            return items.size() - deadReady;
        }

        int liveDelayed() {
            return delayed.size() - deadDelayed;
        }

        /** Takes one cancelled copy of the item (from the delayed or the ready side) off the books; true when there was one. */
        boolean takeDead(WorkItem it, boolean fromDelayed) {
            Track t = dead.get(it);
            if (t == null) {
                return false;
            }
            if (fromDelayed) {
                if (t.delayed == 0) {
                    return false;
                }
                t.delayed--;
                deadDelayed--;
            } else {
                if (t.ready == 0) {
                    return false;
                }
                t.ready--;
                deadReady--;
            }
            if (t.delayed == 0 && t.ready == 0) {
                dead.remove(it);
            }
            return true;
        }

        /** Skips cancelled items at the head of the ready queue; true while a live ready item is at the head. */
        boolean skipDeadHead() {
            while (deadReady > 0 && !items.isEmpty() && takeDead(items.peekFirst(), false)) {
                items.pollFirst();
            }
            return !items.isEmpty();
        }

        /** Physically removes every cancelled copy of an item (rare: an item submitted again after it was cancelled). */
        void purgeDead(WorkItem item) {
            Track t = dead.remove(item);
            if (t != null) {
                items.removeIf(i -> i == item);
                delayed.removeIf(d -> d.item() == item);
                deadReady -= t.ready;
                deadDelayed -= t.delayed;
            }
        }

        void dropAllIfNoLive() {
            if (liveReady() == 0 && liveDelayed() == 0) {
                items.clear();
                delayed.clear();
                tracked.clear();
                dead.clear();
                deadReady = 0;
                deadDelayed = 0;
            }
        }

        void clearAll() {
            items.clear();
            delayed.clear();
            tracked.clear();
            dead.clear();
            deadReady = 0;
            deadDelayed = 0;
        }
    }

    /** Copies of one item in the ready queue and in the delayed queue. */
    private static final class Track {
        int ready;
        int delayed;
    }

    /** One allowance's use statistics. */
    private static final class Stats {
        final long[] ring = new long[RING];
        int ringCount;
        long ticksWorked;
        long totalNanos;
        long maxNanos;
        long itemsRun;
        /** The same per working tick, in thread CPU time (only filled while a test sets {@link #cpuClock}). */
        final long[] cpuRing = new long[RING];
        int cpuRingCount;
        long cpuTicks;
        long cpuTotal;
        long cpuMax;
        long cpuItems;
    }

    // ---- test-only CPU timing (lq-311): thread CPU time beside wall time, GC counted across each item ----

    /**
     * Test-only: a thread CPU clock in nanoseconds (null = off, the production state: one null check per item and nothing else).
     * While set, every item is also timed in CPU, GC counts are read around it, and pauses are told apart from work. The budget and
     * the predictive stop stay on wall time.
     */
    private static volatile java.util.function.LongSupplier cpuClock;
    /** Measurement constant: an item whose wall time exceeds its CPU time by at least this much is counted as a pause, not work. */
    public static final long PAUSE_GAP_NANOS = 50_000L;
    /** Measurement constant: an item of at least this much CPU time is listed (class, stage, tick) for the bench notes. */
    public static final long HEAVY_CPU_NANOS = 200_000L;
    private static final int WORST_PAUSES = 8;
    private static final int HEAVY_LIST = 200;
    private static java.lang.management.GarbageCollectorMXBean[] gcBeans;
    private static final long[] ITEM_MAX_CPU = new long[WorkClass.values().length];
    private static long pauseGc;
    private static long pauseOther;
    private static int itemStage = -1;
    private static long itemStageNanos;

    /** One pause item: its class, wall and CPU time, GC collections and GC milliseconds that ran across it, and the server tick. */
    public record PauseItem(String workClass, long wallNanos, long cpuNanos, long gcCount, long gcMillis, long serverTick) {
    }

    /**
     * One item of {@link #HEAVY_CPU_NANOS} or more CPU time: the longest timed stage run inside it (wall) is kept as the hint.
     * lq-311 p2a2: allocated bytes, process page faults (-1 = not available), classes loaded and JIT milliseconds across the item,
     * the CPU of each stage run inside it ({@code STAGE=nanos,...}) and the CPU outside every stage.
     */
    public record HeavyItem(String workClass, long cpuNanos, long wallNanos, String stage, long stageNanos, long serverTick,
                            long allocBytes, long pageFaults, long classes, long jitMillis, String stageCpu, long outsideCpu,
                            long uptimeMs, int coreStart, int coreEnd, boolean firstRun) {
    }

    // ---- p2a4: the logical processor each item ran on (test only, same switch as the CPU clock) ----
    private static volatile java.util.function.LongSupplier coreClock;
    private static final long[] CORE_ITEMS = new long[256];

    /** Test-only: a "current logical processor number" reader (null = none). Server thread. */
    public static void setCoreClock(java.util.function.LongSupplier clock) {
        coreClock = clock;
    }

    /** Items started on each logical processor number since the reset (index = number, capped at 255). */
    public static long[] coreItems() {
        return CORE_ITEMS.clone();
    }

    private static java.lang.management.RuntimeMXBean runtimeBean;

    // ---- p2a2: allocation, page faults, class loading and JIT beside CPU (test only, same switch as the CPU clock) ----
    private static volatile java.util.function.LongSupplier pageFaultClock;
    private static com.sun.management.ThreadMXBean threadBean;
    private static java.lang.management.ClassLoadingMXBean classBean;
    private static java.lang.management.CompilationMXBean jitBean;
    private static final int ITEM_STATS_MAX = 200_000;
    private static long[] statAlloc = new long[4096];
    private static long[] statFaults = new long[4096];
    private static int statCount;
    private static long statOverflow;
    private static final int ITEM_STAGES = 32;
    private static final int[] itemStageIdx = new int[ITEM_STAGES];
    private static final long[] itemStageCpu = new long[ITEM_STAGES];
    private static int itemStageRuns;

    /** Test-only: a process page-fault counter (null = none: reported as -1). Server thread. */
    public static void setPageFaultClock(java.util.function.LongSupplier clock) {
        pageFaultClock = clock;
    }

    /** The CPU reading for a stage start while the CPU clock is set, else 0 (so callers' timing lines stay one call). */
    public static long stageClock() {
        java.util.function.LongSupplier c = cpuClock;
        return c == null ? 0L : c.getAsLong();
    }

    /** Per item over the window: {@code count, alloc median, alloc p99, page-fault median, page-fault p99, items not kept}. */
    public static long[] itemStats() {
        int n = statCount;
        if (n == 0) {
            return new long[] {0, 0, 0, 0, 0, statOverflow};
        }
        long[] a = Arrays.copyOf(statAlloc, n);
        long[] f = Arrays.copyOf(statFaults, n);
        Arrays.sort(a);
        Arrays.sort(f);
        int p99 = Math.min(n - 1, (int) Math.ceil(n * 0.99) - 1);
        return new long[] {n, a[n / 2], a[p99], f[n / 2], f[p99], statOverflow};
    }

    private static final java.util.ArrayList<PauseItem> WORST = new java.util.ArrayList<>();
    private static final java.util.ArrayList<HeavyItem> HEAVY = new java.util.ArrayList<>();
    private static long heavyTotal;

    /** Test-only: sets (or with null clears) the CPU clock. Server thread. */
    public static void setCpuClock(java.util.function.LongSupplier clock) {
        cpuClock = clock;
        if (clock == null) {
            pageFaultClock = null;
            coreClock = null;
        }
        if (clock != null && gcBeans == null) {
            gcBeans = java.lang.management.ManagementFactory.getGarbageCollectorMXBeans().toArray(new java.lang.management.GarbageCollectorMXBean[0]);
        }
    }

    public static boolean cpuClockOn() {
        return cpuClock != null;
    }

    private static long allocBytes() {
        if (threadBean == null) {
            threadBean = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
            classBean = java.lang.management.ManagementFactory.getClassLoadingMXBean();
            jitBean = java.lang.management.ManagementFactory.getCompilationMXBean();
        }
        return threadBean.getCurrentThreadAllocatedBytes();
    }

    private static long classCount() {
        return classBean.getTotalLoadedClassCount();
    }

    private static long jitMillis() {
        return jitBean == null ? 0L : jitBean.getTotalCompilationTime();
    }

    private static long gcCountSum() {
        long n = 0;
        for (var b : gcBeans) {
            long c = b.getCollectionCount();
            n += Math.max(c, 0L);
        }
        return n;
    }

    private static long gcTimeSum() {
        long n = 0;
        for (var b : gcBeans) {
            long c = b.getCollectionTime();
            n += Math.max(c, 0L);
        }
        return n;
    }

    /** CPU mean, p99 and max per working tick of one allowance (same ring and p99 rule as {@link #use}); zero when no CPU clock was set. */
    public static Use useCpu(Allowance which) {
        Stats q = STATS[which.ordinal()];
        long mean = q.cpuTicks == 0 ? 0 : q.cpuTotal / q.cpuTicks;
        long p99 = 0;
        if (q.cpuRingCount > 0) {
            long[] copy = Arrays.copyOf(q.cpuRing, Math.min(q.cpuRingCount, RING));
            Arrays.sort(copy);
            p99 = copy[Math.min(copy.length - 1, (int) Math.ceil(copy.length * 0.99) - 1)];
        }
        return new Use(q.cpuTicks, q.cpuItems, mean, p99, q.cpuMax);
    }

    public static long maxItemCpuNanos(WorkClass c) {
        return ITEM_MAX_CPU[c.ordinal()];
    }

    /** Pause items counted since the reset: with a GC across them, and other (safepoint or OS: not told apart without JVM flags). */
    public static long pausesWithGc() {
        return pauseGc;
    }

    public static long pausesOther() {
        return pauseOther;
    }

    public static java.util.List<PauseItem> worstPauses() {
        return java.util.List.copyOf(WORST);
    }

    public static java.util.List<HeavyItem> heavyItems() {
        return java.util.List.copyOf(HEAVY);
    }

    public static long heavyItemTotal() {
        return heavyTotal;
    }

    private static void notePause(WorkClass c, long wall, long cpu, long gcCount, long gcMillis, long tick) {
        if (gcCount > 0) {
            pauseGc++;
        } else {
            pauseOther++;
        }
        PauseItem p = new PauseItem(c.id(), wall, cpu, gcCount, gcMillis, tick);
        if (WORST.size() < WORST_PAUSES) {
            WORST.add(p);
            return;
        }
        int min = 0;
        for (int i = 1; i < WORST.size(); i++) {
            if (WORST.get(i).wallNanos() - WORST.get(i).cpuNanos() < WORST.get(min).wallNanos() - WORST.get(min).cpuNanos()) {
                min = i;
            }
        }
        if (wall - cpu > WORST.get(min).wallNanos() - WORST.get(min).cpuNanos()) {
            WORST.set(min, p);
        }
    }

    /** JVM uptime in ms (the clock of {@code -Xlog:...:uptime}), read only for a heavy item. */
    private static long uptimeNow() {
        if (runtimeBean == null) {
            runtimeBean = java.lang.management.ManagementFactory.getRuntimeMXBean();
        }
        return runtimeBean.getUptime();
    }

    private static void noteHeavy(WorkClass c, long cpu, long wall, long tick, long alloc, long faults, long classes, long jit, int coreStart, int coreEnd) {
        heavyTotal++;
        if (HEAVY.size() < HEAVY_LIST) {
            StringBuilder sb = new StringBuilder();
            long inStages = 0L;
            for (int i = 0; i < itemStageRuns && i < ITEM_STAGES; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(Stage.values()[itemStageIdx[i]].name()).append('=').append(itemStageCpu[i]);
                inStages += itemStageCpu[i];
            }
            if (itemStageRuns > ITEM_STAGES) {
                sb.append(",+").append(itemStageRuns - ITEM_STAGES).append("more");
            }
            if (itemSubRuns > 0) {
                sb.append('|');
                for (int i = 0; i < itemSubRuns && i < ITEM_SUBS; i++) {
                    if (i > 0) {
                        sb.append(',');
                    }
                    sb.append(Stage.values()[itemSubIdx[i]].name()).append('=').append(itemSubCpu[i]);
                }
                if (itemSubRuns > ITEM_SUBS) {
                    sb.append(",+").append(itemSubRuns - ITEM_SUBS).append("more");
                }
            }
            HEAVY.add(new HeavyItem(c.id(), cpu, wall, itemStage < 0 ? "-" : Stage.values()[itemStage].name(), itemStageNanos, tick,
                    alloc, faults, classes, jit, sb.toString(), cpu - inStages, uptimeNow(), coreStart, coreEnd, itemFirstRun));
        }
    }

    private static void noteItemStats(long alloc, long faults) {
        if (statCount >= ITEM_STATS_MAX) {
            statOverflow++;
            return;
        }
        if (statCount == statAlloc.length) {
            statAlloc = Arrays.copyOf(statAlloc, statCount * 2);
            statFaults = Arrays.copyOf(statFaults, statCount * 2);
        }
        statAlloc[statCount] = alloc;
        statFaults[statCount] = faults;
        statCount++;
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
        Queue q = QUEUES[which.ordinal()];
        if (q.deadReady > 0 || q.deadDelayed > 0) {
            q.purgeDead(item);
        }
        q.items.addLast(item);
        if (!q.tracked.isEmpty()) {
            Track t = q.tracked.get(item);
            if (t != null) {
                t.ready++;
            }
        }
        ensureListening();
    }

    /** Adds work that becomes runnable at the given server tick (a window between event stages). */
    public static void submitAt(WorkClass which, long dueServerTick, WorkItem item) {
        Queue q = QUEUES[which.ordinal()];
        if (q.deadReady > 0 || q.deadDelayed > 0) {
            q.purgeDead(item);
        }
        q.delayed.add(new Delayed(dueServerTick, delayedSeq++, item));
        // lq-333 p2a7: no lambda here (it runs in an event item: the window wait), so its first run links no call site
        Track tr = q.tracked.get(item);
        if (tr == null) {
            tr = new Track();
            q.tracked.put(item, tr);
        }
        tr.delayed++;
        ensureListening();
    }

    /**
     * Takes a waiting item out of its class queue (an order replaced, a carcass dropped before its end is due); stops the listener
     * when nothing live is left. lq-311 p2a4: an item queued by {@link #submitAt} is marked cancelled in O(1) and skipped when it
     * comes up; any other item is searched for and removed as before. Safe for an item that is not queued.
     */
    public static void cancel(WorkClass which, WorkItem item) {
        Queue q = QUEUES[which.ordinal()];
        Track t = q.tracked.remove(item);
        if (t == null) {
            q.items.remove(item);
            q.delayed.removeIf(d -> d.item() == item);
        } else if (t.ready + t.delayed > 0) {
            Track d = q.dead.get(item);
            if (d == null) {
                d = new Track();
                q.dead.put(item, d);
            }
            d.ready += t.ready;
            d.delayed += t.delayed;
            q.deadReady += t.ready;
            q.deadDelayed += t.delayed;
            q.dropAllIfNoLive();
        }
        if (instance != null && allEmpty()) {
            stopListening();
        }
    }

    /** Work waiting in the class queue, due or not (cancelled items not counted). */
    public static int pending(WorkClass which) {
        Queue q = QUEUES[which.ordinal()];
        return q.liveReady() + q.liveDelayed();
    }

    /** Work in the class queue that is due now (not the due-time items still waiting for their tick). */
    public static int ready(WorkClass which) {
        return QUEUES[which.ordinal()].liveReady();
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
        CAST_COLLECT, CAST_CHECK, CAST_FINISH, ACT_MEMBER, ACT_PREP, PATH_REQUEST, CAST_BEGIN, EVENT_START,
        /** lq-311 p2a3: the event start split in four (EVENT_START stays in the list, unused). */
        START_GUARD, START_EVENT, START_ONSTART, START_SUBMIT,
        /** lq-311 p2a8 sub-stages (CPU only, inside ACT_MEMBER / CAST_FINISH; shown after "|" in a heavy item's stage_cpu). */
        GIVE_ACCEPTS, GIVE_FIND, GIVE_NEWGOAL, GIVE_ADDGOAL, GIVE_FINISH, GIVE_TRACE, GIVE_ASSIGN, GIVE_EXPIRY,
        MEM_LOOKUP, MEM_ENTRY, MEM_HEAD, FIN_SORT, FIN_LOOKUP, FIN_GROUP, FIN_CAST,
        /** lq-311 p2a9: the scavenger cast's finish (sort, the member/note loop, the cast record). */
        SFIN_SELECT, SFIN_MEMBERS, SFIN_CAST,
        /** lq-439 part 2: the everyday sampler. SAMPLE_COLLECT = a gather's first run; SAMPLE = one member's sample (with its trigger);
         *  SAMPLE_BOX and SAMPLE_REPICK are sub-stages inside SAMPLE (recorded with recordSub, CPU only). */
        SAMPLE_COLLECT, SAMPLE, SAMPLE_BOX, SAMPLE_REPICK, SAMPLE_RAY,
        /** lq-439 g4g: one run of the index ghost sweep. */
        INDEX_SWEEP,
        /** PROVISIONAL(ga): group awareness: the box query, the cells, one leader ray, the orders. */
        GA_GATHER, GA_CELLS, GA_RAY, GA_ORDERS
    }

    // ---- p2a9: CPU samples kept for the bench's verdict (test only: filled only while the CPU clock is on) ----
    private static final int CPU_RING = 8192;
    private static final long[][] STAGE_CPU_SAMPLES = new long[Stage.values().length][CPU_RING];
    private static final long[] STAGE_CPU_COUNT = new long[Stage.values().length];
    private static final long[][] CLASS_CPU_SAMPLES = new long[WorkClass.values().length][CPU_RING];
    private static final long[] CLASS_CPU_COUNT = new long[WorkClass.values().length];
    /** Set when an item's stage ran for the first time since the reset (that item is the cold first run of the stage in the cell). */
    private static boolean itemFirstRun;

    private static void noteStageCpu(int i, long nanos) {
        long k = STAGE_CPU_COUNT[i]++;
        if (k == 0) {
            itemFirstRun = true;
        }
        STAGE_CPU_SAMPLES[i][(int) (k % CPU_RING)] = nanos;
    }

    /** Test only: the CPU of every run of a stage since the reset (the last 8192 at most). */
    public static long[] stageCpuSamples(Stage s) {
        int i = s.ordinal();
        return Arrays.copyOf(STAGE_CPU_SAMPLES[i], (int) Math.min(STAGE_CPU_COUNT[i], CPU_RING));
    }

    /** Test only: the CPU of every item of a class since the reset (the last 8192 at most). */
    public static long[] classCpuSamples(WorkClass c) {
        int i = c.ordinal();
        return Arrays.copyOf(CLASS_CPU_SAMPLES[i], (int) Math.min(CLASS_CPU_COUNT[i], CPU_RING));
    }

    private static final int ITEM_SUBS = 96;
    private static final int[] itemSubIdx = new int[ITEM_SUBS];
    private static final long[] itemSubCpu = new long[ITEM_SUBS];
    private static int itemSubRuns;

    /** lq-311 p2a8, test only: a sub-stage's CPU for the item in progress ({@code cpuStart} from {@link #stageClock()}; 0 = none). */
    public static void recordSub(Stage s, long cpuStart) {
        java.util.function.LongSupplier c = cpuClock;
        if (c != null && cpuStart != 0L) {
            int k = itemSubRuns++;
            long nanos = c.getAsLong() - cpuStart;
            noteStageCpu(s.ordinal(), nanos);
            if (k < ITEM_SUBS) {
                itemSubIdx[k] = s.ordinal();
                itemSubCpu[k] = nanos;
            }
            // the aggregate (count, mean, p99, max) for the bench's stage line; no effect on the item's longest-stage hint
            int i = s.ordinal();
            STAGE_SAMPLES[i][(int) (STAGE_COUNT[i] % STAGE_RING)] = nanos;
            STAGE_COUNT[i]++;
            STAGE_TOTAL[i] += nanos;
            if (nanos > STAGE_MAX[i]) {
                STAGE_MAX[i] = nanos;
            }
        }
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

    /** lq-333 p2a6, test only: while set, one log line per events-allowance tick with ready work, per item run, and each stage mark. */
    private static volatile boolean eventTrace;
    private static long traceTick;

    public static void setEventTrace(boolean on) {
        eventTrace = on;
    }

    public static boolean eventTrace() {
        return eventTrace;
    }

    /** A stage mark in the trace (callers read {@link #eventTrace()} first). */
    public static void traceMark(String what) {
        if (eventTrace) {
            LOG.info("WBTRACE tick={} mark={} classes={}", traceTick, what,
                    java.lang.management.ManagementFactory.getClassLoadingMXBean().getTotalLoadedClassCount());
        }
    }

    /** Server thread only. Callers read {@link #stageTiming()} first so an untimed run does no clock reads. */
    public static void recordStage(Stage s, long nanos) {
        int i = s.ordinal();
        STAGE_SAMPLES[i][(int) (STAGE_COUNT[i] % STAGE_RING)] = nanos;
        STAGE_COUNT[i]++;
        STAGE_TOTAL[i] += nanos;
        if (nanos > itemStageNanos) {
            itemStageNanos = nanos;
            itemStage = i;
        }
        if (nanos > STAGE_MAX[i]) {
            STAGE_MAX[i] = nanos;
        }
    }

    /**
     * As {@link #recordStage(Stage, long)}, and while the CPU clock is set also keeps the stage's CPU time for the item in progress
     * ({@code cpuStart} is {@link #stageClock()} read at the stage start; 0 = none).
     */
    public static void recordStage(Stage s, long nanos, long cpuStart) {
        recordStage(s, nanos);
        java.util.function.LongSupplier c = cpuClock;
        if (c != null && cpuStart != 0L) {
            int k = itemStageRuns++;
            if (k < ITEM_STAGES) {
                itemStageIdx[k] = s.ordinal();
                itemStageCpu[k] = c.getAsLong() - cpuStart;
            }
            noteStageCpu(s.ordinal(), c.getAsLong() - cpuStart);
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
        Arrays.fill(ITEM_MAX_CPU, 0L);
        Arrays.fill(STAGE_CPU_COUNT, 0L);
        Arrays.fill(CLASS_CPU_COUNT, 0L);
        pauseGc = 0;
        pauseOther = 0;
        heavyTotal = 0;
        Arrays.fill(CORE_ITEMS, 0L);
        WORST.clear();
        HEAVY.clear();
        statCount = 0;
        statOverflow = 0;
        for (Stats q : STATS) {
            q.cpuRingCount = 0;
            q.cpuTicks = 0;
            q.cpuTotal = 0;
            q.cpuMax = 0;
            q.cpuItems = 0;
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
            q.clearAll();
        }
        Arrays.fill(WINDOW_SPENT, 0L);
        stopListening();
    }

    private static boolean allEmpty() {
        for (Queue q : QUEUES) {
            if (q.liveReady() > 0 || q.liveDelayed() > 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean anyReady(Allowance a) {
        for (WorkClass c : WorkClass.values()) {
            if (c.allowance() == a && QUEUES[c.ordinal()].liveReady() > 0) {
                return true;
            }
        }
        return false;
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        long now = event.getServer().getTickCount();
        traceTick = now;
        for (Queue q : QUEUES) {
            while (!q.delayed.isEmpty() && q.delayed.peek().due() <= now) {
                WorkItem moved = q.delayed.poll().item();
                if (q.deadDelayed > 0 && q.takeDead(moved, true)) {
                    continue;
                }
                q.items.addLast(moved);
                Track mt = q.tracked.isEmpty() ? null : q.tracked.get(moved);
                if (mt != null) {
                    mt.delayed--;
                    mt.ready++;
                }
            }
            if (q.deadReady == q.items.size() && q.deadDelayed == q.delayed.size()) {
                q.dropAllIfNoLive();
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
                if (eventTrace && a == Allowance.EVENTS && remaining <= 0 && anyReady(a)) {
                    LOG.info("WBTRACE tick={} CAPSKIP remainingNs={} inWindowNs={}", now, remaining, inWindow);
                }
                continue;
            }
            int heldBack = 0;
            long heldAvg = 0L;
            Stats st = STATS[a.ordinal()];
            long budget = Math.min(BOX_NANOS, remaining);
            long t0 = System.nanoTime();
            long spent = 0L;
            WorkClass[] mine = classesOf(a); // read each working tick: the class-to-allowance table is data and can reload
            int n = mine.length;
            int start = (int) (now % n); // fair start: the scan begins one class later each tick
            boolean ranOne = false;
            long tickCpu = 0L;
            int tickItems = 0;
            long tickLongest = 0L;
            for (int k = 0; k < n; k++) {
                WorkClass c = mine[(start + k) % n];
                Queue q = QUEUES[c.ordinal()];
                while (q.skipDeadHead() && spent < budget) {
                    // predictive stop: skip an item the class's average cost says would pass the box (one item always runs)
                    if (ranOne && spent + AVG_NANOS[c.ordinal()] > budget) {
                        heldBack++;
                        heldAvg = AVG_NANOS[c.ordinal()];
                        break;
                    }
                    ranOne = true;
                    long before = spent;
                    WorkItem item = q.items.pollFirst();
                    Track ot = q.tracked.isEmpty() ? null : q.tracked.get(item);
                    if (ot != null) {
                        ot.ready--;
                    }
                    java.util.function.LongSupplier cpu = cpuClock; // test-only; null in production
                    long c0 = 0L;
                    long gcN0 = 0L;
                    long gcT0 = 0L;
                    long al0 = 0L;
                    long pf0 = 0L;
                    long cl0 = 0L;
                    long jt0 = 0L;
                    java.util.function.LongSupplier pfc = null;
                    int coreS = -1;
                    if (cpu != null) {
                        java.util.function.LongSupplier cc = coreClock;
                        coreS = cc == null ? -1 : (int) cc.getAsLong();
                        itemStage = -1;
                        itemStageNanos = 0L;
                        itemStageRuns = 0;
                        itemSubRuns = 0;
                        itemFirstRun = false;
                        gcN0 = gcCountSum();
                        gcT0 = gcTimeSum();
                        pfc = pageFaultClock;
                        al0 = allocBytes();
                        pf0 = pfc == null ? 0L : pfc.getAsLong();
                        cl0 = classCount();
                        jt0 = jitMillis();
                        c0 = cpu.getAsLong(); // innermost: the extra reads above stay outside the CPU window
                    }
                    try {
                        if (!item.run()) {
                            q.items.addLast(item);
                            if (ot != null && q.tracked.get(item) == ot) {
                                ot.ready++;
                            }
                        }
                    } catch (RuntimeException e) {
                        LOG.warn("World brain work item failed and was dropped", e);
                    }
                    if (ot != null && ot.ready == 0 && ot.delayed == 0 && q.tracked.get(item) == ot) {
                        q.tracked.remove(item);
                    }
                    st.itemsRun++;
                    long itemCpu = 0L;
                    if (cpu != null) {
                        itemCpu = cpu.getAsLong() - c0;
                    }
                    spent = System.nanoTime() - t0;
                    long cost = spent - before;
                    if (cpu != null) {
                        long gcDn = gcCountSum() - gcN0;
                        long gcDt = gcTimeSum() - gcT0;
                        tickCpu += itemCpu;
                        st.cpuItems++;
                        CLASS_CPU_SAMPLES[c.ordinal()][(int) (CLASS_CPU_COUNT[c.ordinal()]++ % CPU_RING)] = itemCpu;
                        if (itemCpu > ITEM_MAX_CPU[c.ordinal()]) {
                            ITEM_MAX_CPU[c.ordinal()] = itemCpu;
                        }
                        if (cost - itemCpu >= PAUSE_GAP_NANOS) {
                            notePause(c, cost, itemCpu, gcDn, gcDt, now);
                        }
                        long dAlloc = allocBytes() - al0;
                        long dFaults = pfc == null ? -1L : pfc.getAsLong() - pf0;
                        noteItemStats(dAlloc, Math.max(dFaults, 0L));
                        java.util.function.LongSupplier cc2 = coreClock;
                        int coreE = cc2 == null ? -1 : (int) cc2.getAsLong();
                        if (coreS >= 0) {
                            CORE_ITEMS[Math.min(coreS, CORE_ITEMS.length - 1)]++;
                        }
                        if (itemCpu >= HEAVY_CPU_NANOS) {
                            noteHeavy(c, itemCpu, cost, now, dAlloc, dFaults, classCount() - cl0, jitMillis() - jt0, coreS, coreE);
                        }
                    }
                    tickItems++;
                    tickLongest = Math.max(tickLongest, cost);
                    if (cost > ITEM_MAX[c.ordinal()]) {
                        ITEM_MAX[c.ordinal()] = cost;
                    }
                    long avg = AVG_NANOS[c.ordinal()];
                    AVG_NANOS[c.ordinal()] = avg == 0 ? cost : avg + ((cost - avg) >> AVG_SHIFT);
                    if (eventTrace && a == Allowance.EVENTS) {
                        LOG.info("WBTRACE tick={} ITEM class={} costNs={} avgBefore={} avgAfter={} classesLoadedTotal={}", now, c, cost, avg,
                                AVG_NANOS[c.ordinal()], java.lang.management.ManagementFactory.getClassLoadingMXBean().getTotalLoadedClassCount());
                    }
                }
            }
            if (eventTrace && a == Allowance.EVENTS) {
                LOG.info("WBTRACE tick={} EVENTS items={} spentNs={} budgetNs={} remainingNs={} heldBack={} heldAvgNs={}", now, tickItems, spent,
                        budget, remaining, heldBack, heldAvg);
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
            if (cpuClock != null) {
                st.cpuRing[(int) (st.cpuTicks % RING)] = tickCpu;
                st.cpuRingCount = (int) Math.min(RING, st.cpuTicks + 1);
                st.cpuTicks++;
                st.cpuTotal += tickCpu;
                st.cpuMax = Math.max(st.cpuMax, tickCpu);
            }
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
