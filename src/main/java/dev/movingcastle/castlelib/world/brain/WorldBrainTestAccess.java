package dev.movingcastle.castlelib.world.brain;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

/**
 * The one surface the pack tests reach by reflection (they compile against a Castle Lib jar that may lack this package):
 * public static methods with plain types only. Not for other mods.
 */
public final class WorldBrainTestAccess {
    private WorldBrainTestAccess() {
    }

    /** Turns the brain on or off for one level on a GameTest server (cleared when the level unloads). */
    public static void enableFor(ServerLevel level, boolean on) {
        WorldBrain.setTestOn(level, on);
    }

    /** Whether the brain works on this level now. */
    public static boolean isActive(ServerLevel level) {
        return WorldBrain.active(level);
    }

    /** -1 follow the config file, 0 force the switch off, 1 force it on. */
    public static void setSwitch(int value) {
        WorldBrain.setConfigOverride(value);
    }

    public static boolean onGameTestServer() {
        return WorldBrain.onGameTestServer();
    }

    public static int indexedCount(ServerLevel level) {
        return BrainIndex.count(level);
    }

    public static boolean isIndexed(ServerLevel level, int entityId) {
        return BrainIndex.contains(level, entityId);
    }

    /** Sorted entity ids indexed in the chunk with this packed long. */
    public static int[] indexedIn(ServerLevel level, long chunk) {
        return BrainIndex.idsIn(level, chunk);
    }

    /** The index invariant: {@code [set sizes sum, where size, ghosts, largest set, its live count, byMode sum, sets]}. */
    public static long[] indexAudit(ServerLevel level) {
        return BrainIndex.audit(level);
    }

    public static long indexDoubleAdds() {
        return BrainIndex.doubleAdds();
    }

    public static long crossings() {
        return BrainIndex.crossings();
    }

    public static void setTiming(boolean on) {
        BrainIndex.setTiming(on);
    }

    /** The mode the loaded data gives an entity type id: {@code none}, {@code directed} or {@code observed}. */
    public static String modeOf(String entityTypeId) {
        return BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(entityTypeId))
                .map(t -> WorldBrainTables.modeOf(t).getSerializedName()).orElse("none");
    }

    public static int brainGoalPriorityOf(String entityTypeId) {
        return BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(entityTypeId))
                .flatMap(WorldBrainTables::entryFor).flatMap(ModeEntry::brainGoalPriority).orElse(-1);
    }

    /**
     * Resolves a type against two made-up entries (first and second), to test "id beats tag, then priority, then file id".
     * Entries are given as type reference lists ({@code "minecraft:cow"} or {@code "#minecraft:undead"}), a mode name and a priority.
     * Returns the winning mode name, or {@code none}.
     */
    public static String resolveDemo(String entityTypeId, String[] types1, String mode1, int priority1, String[] types2,
            String mode2, int priority2) {
        var type = BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(entityTypeId));
        List<WorldBrainTables.Ranked> list = new ArrayList<>();
        list.add(demo("castlelib:demo_a", types1, mode1, priority1));
        list.add(demo("castlelib:demo_b", types2, mode2, priority2));
        return WorldBrainTables.resolve(type, WorldBrainTables.sorted(list)).map(e -> e.mode().getSerializedName()).orElse("none");
    }

    private static WorldBrainTables.Ranked demo(String id, String[] types, String mode, int priority) {
        List<ModeEntry.TypeRef> refs = new ArrayList<>();
        for (String s : types) {
            boolean tag = s.startsWith("#");
            refs.add(new ModeEntry.TypeRef(tag, ResourceLocation.parse(tag ? s.substring(1) : s)));
        }
        BrainMode m = BrainMode.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, new com.google.gson.JsonPrimitive(mode))
                .getOrThrow(IllegalArgumentException::new);
        return new WorldBrainTables.Ranked(ResourceLocation.parse(id), new ModeEntry(1, refs, m, priority,
                java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(),
                java.util.Optional.empty()));
    }

    // ---- orders (part 1b) ----

    /** kind: 0 FLEE_FROM, 1 GO_TO, 2 STAY_NEAR. Returns whether the mob accepted. {@code amount} is the distance or radius. */
    public static boolean give(Mob mob, int kind, double x, double y, double z, double amount, double speed, int delay, int expiry) {
        net.minecraft.world.phys.Vec3 p = new net.minecraft.world.phys.Vec3(x, y, z);
        Order o = switch (kind) {
            case 0 -> Order.fleeFrom(p, amount, null, speed, delay, expiry);
            case 1 -> Order.goTo(p, speed, delay, expiry);
            default -> Order.stayNear(p, amount, speed, delay, expiry);
        };
        return BrainOrders.give(mob, o);
    }

    public static void cancel(Mob mob) {
        BrainOrders.cancel(mob);
    }

    public static boolean hasOrder(Mob mob) {
        return BrainOrders.current(mob) != null;
    }

    /** Number of BrainGoal instances on the mob's goal selector. */
    public static int brainGoalCount(Mob mob) {
        int n = 0;
        for (var g : mob.goalSelector.getAvailableGoals()) {
            if (g.getGoal() instanceof BrainGoal) {
                n++;
            }
        }
        return n;
    }

    /** Whether the mob's brain goal is running now. */
    public static boolean brainGoalRunning(Mob mob) {
        return mob.goalSelector.getAvailableGoals().stream().anyMatch(g -> g.getGoal() instanceof BrainGoal && g.isRunning());
    }

    /** Simple class names of the goals running now, in selector order. */
    public static String runningGoals(Mob mob) {
        StringBuilder sb = new StringBuilder();
        for (var g : mob.goalSelector.getAvailableGoals()) {
            if (g.isRunning()) {
                sb.append(g.getGoal().getClass().getSimpleName()).append('@').append(g.getPriority()).append(' ');
            }
        }
        return sb.toString().trim();
    }

    /** The game tick the mob's first path request of its current or last order started, or -1. */
    public static long firstPathTick(Mob mob) {
        return BrainOrders.firstRequestTickOf(mob);
    }

    /** Every goal of the mob with priority and running flag (diagnostics). */
    public static String allGoals(Mob mob) {
        StringBuilder sb = new StringBuilder();
        for (var g : mob.goalSelector.getAvailableGoals()) {
            sb.append(g.getGoal().getClass().getSimpleName()).append('@').append(g.getPriority()).append(g.isRunning() ? "*" : "").append(' ');
        }
        return sb + "held=" + BrainOrders.heldCount() + " goal=" + (BrainOrders.goalOf(mob) != null) + " removed=" + mob.getRemovalReason() + " health=" + mob.getHealth() + " tick=" + mob.tickCount + " gt=" + mob.level().getGameTime()
                + " hurtBy=" + mob.getLastHurtByMob();
    }

    public static int maxPathStartsPerTick() {
        return BrainOrders.maxStartsPerTick();
    }

    public static void resetOrderStats() {
        BrainOrders.resetStats();
    }

    /** The give tick and start tick of the mob's newest order ({give, start}), or null (lq-333 p2a7). */
    public static long[] lastOrderTicks(Mob mob) {
        return BrainOrders.lastOrderTicks(mob);
    }

    public static String[] trace(Mob mob) {
        return BrainOrders.trace(mob).toArray(new String[0]);
    }

    /** Queues {@code count} items that each busy-wait {@code micros} microseconds; events queue or everyday queue. */
    public static void submitBurn(boolean events, int count, int micros) {
        for (int i = 0; i < count; i++) {
            BrainClock.submit(events ? WorkClass.EVENT_CAST : WorkClass.NEAR_PULSE, () -> {
                long end = System.nanoTime() + micros * 1000L;
                while (System.nanoTime() < end) {
                    Thread.onSpinWait();
                }
                BURN_DONE.incrementAndGet();
                return true;
            });
        }
    }

    private static final java.util.concurrent.atomic.AtomicInteger BURN_DONE = new java.util.concurrent.atomic.AtomicInteger();

    public static int burnDone() {
        return BURN_DONE.get();
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger> CLASS_BURN_DONE =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** Queues {@code count} busy-wait items of {@code micros} microseconds on one named work class (part 1h clock test). */
    public static void submitBurnClass(String classId, int count, int micros) {
        WorkClass target = null;
        for (WorkClass c : WorkClass.values()) {
            if (c.id().equals(classId)) {
                target = c;
            }
        }
        if (target == null) {
            throw new IllegalArgumentException("unknown work class " + classId);
        }
        java.util.concurrent.atomic.AtomicInteger done = CLASS_BURN_DONE.computeIfAbsent(classId, k -> new java.util.concurrent.atomic.AtomicInteger());
        for (int i = 0; i < count; i++) {
            BrainClock.submit(target, () -> {
                long end = System.nanoTime() + micros * 1000L;
                while (System.nanoTime() < end) {
                    Thread.onSpinWait();
                }
                done.incrementAndGet();
                return true;
            });
        }
    }

    public static int burnDoneClass(String classId) {
        var d = CLASS_BURN_DONE.get(classId);
        return d == null ? 0 : d.get();
    }

    /** Drops all queued clock work and the done counters (part 1h clock test). */
    public static void clockClear() {
        BrainClock.clear();
        dev.movingcastle.castlelib.world.brain.event.HerdSampler.resetGatherPending();
        CLASS_BURN_DONE.clear();
    }

    /** The allowance's last working tick: server tick, spent ns, box ns, items run, longest item ns. */
    public static long[] clockLastTick(boolean events) {
        var t = BrainClock.lastTick(events ? BrainClock.Allowance.EVENTS : BrainClock.Allowance.EVERYDAY);
        return new long[] {t.serverTick(), t.spent(), t.budget(), t.items(), t.longestItem()};
    }

    /** Which allowance a work class is bound to now, as a boolean: true for events. */
    public static boolean classIsEvents(String classId) {
        for (WorkClass c : WorkClass.values()) {
            if (c.id().equals(classId)) {
                return c.allowance() == BrainClock.Allowance.EVENTS;
            }
        }
        throw new IllegalArgumentException("unknown work class " + classId);
    }

    public static int clockPending(boolean events) {
        return BrainClock.pending(events ? BrainClock.Allowance.EVENTS : BrainClock.Allowance.EVERYDAY);
    }

    public static boolean clockListening() {
        return BrainClock.listening();
    }

    /** Worst nanoseconds one allowance spent in a single tick since the last reset. */
    public static long clockMaxNanos(boolean events) {
        return BrainClock.use(events ? BrainClock.Allowance.EVENTS : BrainClock.Allowance.EVERYDAY).maxNanos();
    }

    public static long clockMeanNanos(boolean events) {
        return BrainClock.use(events ? BrainClock.Allowance.EVENTS : BrainClock.Allowance.EVERYDAY).meanNanos();
    }

    /** p99 nanoseconds per working tick of one allowance since the last reset (part 1e bench; a read of BrainClock's own ring). */
    public static long clockP99Nanos(boolean events) {
        return BrainClock.use(events ? BrainClock.Allowance.EVENTS : BrainClock.Allowance.EVERYDAY).p99Nanos();
    }

    /** Longest single item per work class since the last reset, as {@code id=nanos} lines (part 1e bench). */
    public static String[] clockMaxItemNanos() {
        List<String> out = new ArrayList<>();
        for (WorkClass c : WorkClass.values()) {
            out.add(c.id() + "=" + BrainClock.maxItemNanos(c));
        }
        return out.toArray(new String[0]);
    }

    // ---- lq-311: thread CPU timing of work items, pauses told apart (test only) ----

    /** Sets the thread CPU clock (nanoseconds, server thread) BrainClock reads around each item; null clears it. Argument: a {@code LongSupplier}. */
    public static void setCpuClock(Object clock) {
        BrainClock.setCpuClock((java.util.function.LongSupplier) clock);
    }

    private static BrainClock.Allowance allowance(boolean events) {
        return events ? BrainClock.Allowance.EVENTS : BrainClock.Allowance.EVERYDAY;
    }

    public static long clockCpuMeanNanos(boolean events) {
        return BrainClock.useCpu(allowance(events)).meanNanos();
    }

    public static long clockCpuP99Nanos(boolean events) {
        return BrainClock.useCpu(allowance(events)).p99Nanos();
    }

    public static long clockCpuMaxNanos(boolean events) {
        return BrainClock.useCpu(allowance(events)).maxNanos();
    }

    /** Longest single item per work class in CPU time, as {@code id=nanos} (same form as {@link #clockMaxItemNanos()}). */
    public static String[] clockMaxItemCpuNanos() {
        List<String> out = new ArrayList<>();
        for (WorkClass c : WorkClass.values()) {
            out.add(c.id() + "=" + BrainClock.maxItemCpuNanos(c));
        }
        return out.toArray(new String[0]);
    }

    /** Pause items since the reset: {gc ran across them, other (safepoint or OS)}. */
    public static long[] clockPauseCounts() {
        return new long[] {BrainClock.pausesWithGc(), BrainClock.pausesOther()};
    }

    /** The worst pause items: {@code class wall_ns cpu_ns gc_n gc_ms tick}. */
    public static String[] clockWorstPauses() {
        List<String> out = new ArrayList<>();
        for (var p : BrainClock.worstPauses()) {
            out.add(p.workClass() + " wall=" + p.wallNanos() + " cpu=" + p.cpuNanos() + " gc_n=" + p.gcCount() + " gc_ms=" + p.gcMillis() + " tick=" + p.serverTick());
        }
        return out.toArray(new String[0]);
    }

    /** Items of 200 us or more CPU: {@code class cpu_ns wall_ns longest_stage(wall ns) tick}; the first entry of the array is the total count. */
    public static String[] clockHeavyItems() {
        List<String> out = new ArrayList<>();
        out.add("total=" + BrainClock.heavyItemTotal());
        for (var h : BrainClock.heavyItems()) {
            out.add(h.workClass() + " cpu=" + h.cpuNanos() + " wall=" + h.wallNanos() + " stage=" + h.stage() + "/" + h.stageNanos() + " tick=" + h.serverTick()
                    + " alloc_bytes=" + h.allocBytes() + " page_faults=" + (h.pageFaults() < 0 ? "n/a" : String.valueOf(h.pageFaults()))
                    + " classes=" + h.classes() + " jit_ms=" + h.jitMillis() + " stage_cpu=[" + h.stageCpu() + "] outside_cpu=" + h.outsideCpu() + " uptime_ms=" + h.uptimeMs()
                    + " core_start=" + (h.coreStart() < 0 ? "n/a" : String.valueOf(h.coreStart())) + " core_end=" + (h.coreEnd() < 0 ? "n/a" : String.valueOf(h.coreEnd()))
                    + " first_run=" + (h.firstRun() ? "yes" : "no"));
        }
        return out.toArray(new String[0]);
    }

    /**
     * lq-311 p2a3: a whole cast of a herd flight at a position (the slices run back to back), as {@code members=id,id,...} then each note.
     * {@code alarmedId} is the alarmed animal. Changes nothing but the index (stale ids found are dropped).
     */
    public static String[] castHerd(ServerLevel level, String eventId, int alarmedId, double x, double y, double z) {
        var named = dev.movingcastle.castlelib.world.brain.event.EventTables.get(ResourceLocation.parse(eventId));
        if (named == null) {
            return new String[] {"no event instance " + eventId};
        }
        var kind = dev.movingcastle.castlelib.world.brain.event.EventKinds.get(named.entry().kind());
        var cast = kind.cast(level, named.entry(), new dev.movingcastle.castlelib.world.brain.event.EventCause(
                new net.minecraft.world.phys.Vec3(x, y, z), alarmedId, "test", dev.movingcastle.castlelib.world.brain.event.EventCause.Kind.DRY_RUN));
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder("members=");
        for (int i = 0; i < cast.members().size(); i++) {
            sb.append(i > 0 ? "," : "").append(cast.members().get(i));
        }
        out.add(sb.toString());
        out.addAll(cast.notes());
        return out.toArray(new String[0]);
    }

    /** Test-only: a process page-fault counter, a {@code LongSupplier} (null clears; off Windows the bench passes none). */
    public static void setPageFaultClock(Object clock) {
        BrainClock.setPageFaultClock((java.util.function.LongSupplier) clock);
    }

    /** Test-only (p2a4): the current-logical-processor reader, a {@code LongSupplier} (null clears). Set after the CPU clock. */
    public static void setCoreClock(Object clock) {
        BrainClock.setCoreClock((java.util.function.LongSupplier) clock);
    }

    /** Items started on each logical processor number since the reset (index = processor number). */
    public static long[] clockCoreItems() {
        return BrainClock.coreItems();
    }

    /** Over every item since the reset: {@code count, alloc median, alloc p99, page-fault median, page-fault p99, items not kept}. */
    public static long[] clockItemStats() {
        return BrainClock.itemStats();
    }

    /** Offers a scavenger gathering at a position as a trigger would (guards run, cast queued); the refusal text, or null when queued. */
    public static String triggerGathering(ServerLevel level, double x, double y, double z) {
        var r = dev.movingcastle.castlelib.world.brain.event.EventRunner.trigger(level,
                dev.movingcastle.castlelib.world.brain.event.ScavengerGatheringKind.ID,
                new dev.movingcastle.castlelib.world.brain.event.EventCause(new net.minecraft.world.phys.Vec3(x, y, z), -1, "bench carcass", dev.movingcastle.castlelib.world.brain.event.EventCause.Kind.CARCASS));
        return r == null ? null : r.text();
    }

    // ---- part 1f: stage timing, casts, goal removal, crossing split ----

    /** lq-333 p2a6: the per-tick event trace (WBTRACE log lines) on or off. */
    public static void setEventTrace(boolean on) {
        BrainClock.setEventTrace(on);
    }

    public static void setStageTiming(boolean on) {
        BrainClock.setStageTiming(on);
    }

    /** One stage's cost as {@code count, mean, p99, max} (nanoseconds). Stages: CAST_COLLECT, CAST_CHECK, CAST_FINISH, ACT_MEMBER, ACT_PREP, PATH_REQUEST. */
    public static long[] stageUse(String stage) {
        BrainClock.StageUse u = BrainClock.stageUse(BrainClock.Stage.valueOf(stage));
        return new long[] {u.count(), u.meanNanos(), u.p99Nanos(), u.maxNanos()};
    }

    /** lq-311 p2a9: the scavenger finish's selection against the old full sort on synthetic candidates (see {@code ScavengerGatheringKind.selfCheck}). */
    public static String[] scavengerSelfCheck(int n, int max, long seed, int noteLimit) {
        return dev.movingcastle.castlelib.world.brain.event.ScavengerGatheringKind.selfCheck(n, max, seed, noteLimit);
    }

    /** lq-311 p2a9: the CPU of every run of a stage since the reset (the last 8192 at most), nanoseconds. */
    public static long[] stageCpuSamples(String stage) {
        return BrainClock.stageCpuSamples(BrainClock.Stage.valueOf(stage));
    }

    /** lq-311 p2a9: the CPU of every item of a work class (by id, e.g. {@code event_cast}) since the reset (the last 8192 at most). */
    public static long[] classCpuSamples(String classId) {
        for (WorkClass c : WorkClass.values()) {
            if (c.id().equals(classId)) {
                return BrainClock.classCpuSamples(c);
            }
        }
        return new long[0];
    }

    /** Casts the runner accepted since the last reset (a trigger that passed the guards); the cast itself is queued work. */
    public static long castsQueued() {
        return dev.movingcastle.castlelib.world.brain.event.EventRunner.castsQueued();
    }

    /** Goals taken off mobs whose order ended since the server started. */
    public static long goalsRemoved() {
        return BrainOrders.goalsRemoved();
    }

    /** Work waiting in one class queue, by class id (for example {@code near_pulse}). */
    public static int clockPendingClass(String classId) {
        for (WorkClass c : WorkClass.values()) {
            if (c.id().equals(classId)) {
                return BrainClock.pending(c);
            }
        }
        return -1;
    }

    /** Work due now in one class queue, by class id (not counting due-time items still waiting). */
    public static int clockReadyClass(String classId) {
        for (WorkClass c : WorkClass.values()) {
            if (c.id().equals(classId)) {
                return BrainClock.ready(c);
            }
        }
        return -1;
    }

    /** Mean nanoseconds of chunk-set creation and removal per timed crossing, or -1. */
    public static long meanLifecycleNanos() {
        return BrainIndex.meanLifecycleNanosPerCrossing();
    }

    public static long lifecycleOps() {
        return BrainIndex.lifecycleOps();
    }

    /** Ticks on which one allowance worked since the last reset (part 1e bench). */
    public static long clockWorkTicks(boolean events) {
        return BrainClock.use(events ? BrainClock.Allowance.EVENTS : BrainClock.Allowance.EVERYDAY).ticks();
    }

    /** Mean nanoseconds per timed index crossing since {@link #setTiming(boolean)} last turned on, or -1 (part 1e bench). */
    public static long meanCrossingNanos() {
        return BrainIndex.meanCrossingNanos();
    }

    public static void resetClockStats() {
        BrainClock.resetStats();
        BURN_DONE.set(0);
    }

    // ---- events and the herd flight (part 1c) ----

    /** Clears running events, region and herd cooldowns, and the started counters. */
    public static void resetEvents() {
        dev.movingcastle.castlelib.world.brain.event.EventRunner.reset();
        dev.movingcastle.castlelib.world.brain.event.HerdSampler.dropKept();
    }

    /** lq-439 part 4c: fresh collects the sampler has started (running total). */
    public static long samplerCollects() {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.collects();
    }

    /** lq-439 part 4c: drops the sampler's kept candidate lists, so the next gather collects afresh. */
    public static void samplerDropKept() {
        dev.movingcastle.castlelib.world.brain.event.HerdSampler.dropKept();
    }

    /** lq-439 part 4c: starts or stops counting samples per id (cleared by resetEvents). */
    public static void samplerTrack(boolean on) {
        dev.movingcastle.castlelib.world.brain.event.HerdSampler.trackSamples(on);
    }

    /** World brain h1: true when the sampler walks chunks nearest first (tests written for it are presence-gated on this). */
    public static boolean samplerPerChunk() {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.perChunk();
    }

    /** World brain h1: chunks in the level's current candidate list. */
    public static int samplerLapChunks(ServerLevel level) {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.lapChunks(level);
    }

    /** lq-439 part 4c: times the sampler took this id since tracking began. */
    public static int samplerSampledOf(int id) {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.sampledCount(id);
    }

    // ---- tell hooks: the last call of each, noted by BrainTells (cleared by resetEvents) ----

    /** Whether the brain holds an order or a goal on this mob now. */
    public static boolean brainHolds(Mob mob) {
        return BrainOrders.current(mob) != null || BrainOrders.goalOf(mob) != null;
    }

    public static int tellAlarmMobId() {
        return dev.movingcastle.castlelib.world.brain.event.BrainTells.lastAlarmMobId();
    }

    public static String tellAlarmKind() {
        return dev.movingcastle.castlelib.world.brain.event.BrainTells.lastAlarmKind();
    }

    public static int tellAlarmCalls() {
        return dev.movingcastle.castlelib.world.brain.event.BrainTells.alarmCalls();
    }

    public static int tellGatheringMembers() {
        return dev.movingcastle.castlelib.world.brain.event.BrainTells.lastGatheringMembers();
    }

    public static int tellGatheringCalls() {
        return dev.movingcastle.castlelib.world.brain.event.BrainTells.gatheringCalls();
    }

    public static int tellGatheringEnds() {
        return dev.movingcastle.castlelib.world.brain.event.BrainTells.gatheringEnds();
    }

    // ---- lq-333 p2c: tell counters and forcing ----

    private static final String TELLS = "dev.movingcastle.castlelib.world.brain.event.BrainTells";

    public static int tellAlarmSounds() {
        return dev.movingcastle.castlelib.world.brain.event.BrainTells.alarmSounds();
    }

    public static int tellWatches() {
        return dev.movingcastle.castlelib.world.brain.event.BrainTells.watchesGiven();
    }

    public static int tellBolts() {
        return dev.movingcastle.castlelib.world.brain.event.BrainTells.bolts();
    }

    public static long tellLastBoltTick() {
        return dev.movingcastle.castlelib.world.brain.event.BrainTells.lastBoltTick();
    }

    /** Holds the herd's act this many ticks after the cause (0 off). */
    public static void tellActHold(int ticks) {
        dev.movingcastle.castlelib.world.brain.event.BrainTells.forceActHold(ticks);
    }

    public static int tellSetOut() {
        return dev.movingcastle.castlelib.world.brain.event.BrainTells.setOutCalls();
    }

    public static int tellAtKill() {
        return dev.movingcastle.castlelib.world.brain.event.BrainTells.atKillCalls();
    }

    public static int tellEyeOn() {
        return dev.movingcastle.castlelib.world.brain.event.BrainTells.eyeOn();
    }

    public static int tellEyeOff() {
        return dev.movingcastle.castlelib.world.brain.event.BrainTells.eyeOff();
    }

    public static int tellActiveGatherings() {
        return dev.movingcastle.castlelib.world.brain.event.BrainTells.activeGatherings();
    }

    public static boolean tellTrackerOn() {
        return dev.movingcastle.castlelib.world.brain.event.BrainTells.trackerOn();
    }

    /** Forces the set-out call chance (-1 back to the data's) and the growl interval in ticks (0 back to the data's). */
    public static void tellForce(double setOutChance, int growlTicks) {
        dev.movingcastle.castlelib.world.brain.event.BrainTells.forceSetOutChance(setOutChance);
        dev.movingcastle.castlelib.world.brain.event.BrainTells.forceGrowlTicks(growlTicks);
    }

    /** Offers a herd flight with a cause of the given kind (HURT, SIGHT) as the sampler would; the refusal text, or null when accepted. */
    public static String triggerHerd(ServerLevel level, int alarmedId, double x, double y, double z, String kind) {
        var r = dev.movingcastle.castlelib.world.brain.event.EventRunner.trigger(level,
                dev.movingcastle.castlelib.world.brain.event.HerdFlightKind.ID,
                new dev.movingcastle.castlelib.world.brain.event.EventCause(new net.minecraft.world.phys.Vec3(x, y, z), alarmedId, "test",
                        dev.movingcastle.castlelib.world.brain.event.EventCause.Kind.valueOf(kind)));
        return r == null ? null : r.text();
    }

    /** Whether the mob's current order is a WATCH. */
    public static boolean isWatching(Mob mob) {
        Order o = BrainOrders.current(mob);
        return o != null && o.kind() == Order.Kind.WATCH;
    }

    /** Herd flights started since the last reset. */
    public static int herdFlightsStarted() {
        return dev.movingcastle.castlelib.world.brain.event.EventRunner.started(dev.movingcastle.castlelib.world.brain.event.HerdFlightKind.ID);
    }

    /** Causes whose caller the herd flight re-picked since the last reset (lq-439). */
    public static int herdRepicks() {
        return dev.movingcastle.castlelib.world.brain.event.HerdFlightKind.repicks();
    }

    /** lq-439 part 3: the mob's alarm meter now (decay applied). */
    public static double meterValue(Mob mob) {
        return dev.movingcastle.castlelib.world.brain.event.HerdFlightKind.meterNow(mob.getId(), mob.level().getGameTime(),
                dev.movingcastle.castlelib.world.brain.event.HerdFlightKind.calmTicks());
    }

    /** lq-439 part 3: sets the mob's alarm meter, stamped now. */
    public static void setMeter(Mob mob, double value) {
        dev.movingcastle.castlelib.world.brain.event.HerdFlightKind.setMeterForTest(mob.getId(), mob.level().getGameTime(), value);
    }

    /** lq-439 part 3: watchers on the recheck list. */
    public static int watcherCount() {
        return dev.movingcastle.castlelib.world.brain.event.HerdFlightKind.watcherCount();
    }

    /** lq-439 part 3: watch orders the band gave since the last reset. */
    public static int bandWatches() {
        return dev.movingcastle.castlelib.world.brain.event.HerdFlightKind.bandWatches();
    }

    /** Samples one chosen member now, as the sampler's round-robin would (lq-439 test seam). */
    public static void sampleHerdMember(ServerLevel level, int id) {
        dev.movingcastle.castlelib.world.brain.event.HerdSampler.sampleOne(level, id);
    }

    public static int eventsRunning() {
        return dev.movingcastle.castlelib.world.brain.event.EventRunner.runningCount();
    }

    public static String lastRefusal() {
        return dev.movingcastle.castlelib.world.brain.event.EventRunner.lastRefusal();
    }

    public static long samplerWakes() {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.wakes();
    }

    public static long samplerGathers() {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.gathers();
    }

    /** lq-439 part 4a: sight rays spent by the sampler (running total). */
    public static long samplerRays() {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.raysSpent();
    }

    /** lq-439 part 4a: causes found but not in sight (running total). */
    public static long samplerHidden() {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.causesHidden();
    }

    /** lq-439 part 4b: gap box queries the sampler ran (running total). */
    public static long rosterGapBoxQueries() {
        return BrainIndex.gapBoxQueries();
    }

    /** lq-439 part 4b: the predator types the index never tracks (plus any forced), as sorted type ids. */
    public static String[] rosterGapTypes() {
        List<String> out = new ArrayList<>();
        for (var t : BrainIndex.gapTypes()) {
            out.add(String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(t)));
        }
        java.util.Collections.sort(out);
        return out.toArray(new String[0]);
    }

    /** lq-439 part 4b: forces one type id into the gap list; an empty string clears it. */
    public static void rosterForceGap(String entityTypeId) {
        BrainIndex.forceGapForTest(entityTypeId.isEmpty() ? null
                : java.util.Set.of(BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(entityTypeId))));
    }

    /** lq-439 part 4b: sorted ids in the chunk's predator index. */
    public static int[] rosterPredatorsIn(ServerLevel level, long chunk) {
        BrainIndex.syncRoster(level);
        var set = BrainIndex.predatorsIn(level, chunk);
        if (set == null) {
            return new int[0];
        }
        int[] out = set.toIntArray();
        java.util.Arrays.sort(out);
        return out;
    }

    /** lq-439 part 2: samples that found a cause (running total). */
    public static long samplerCauses() {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.causesFound();
    }

    /** lq-439 part 2: of those, triggers the runner accepted (running total). */
    public static long samplerAccepted() {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.triggersAccepted();
    }

    public static long samplerSampled() {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.sampled();
    }

    public static boolean samplerListening() {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.listening();
    }

    /** Items one allowance has run since the last reset. */
    public static long clockItems(boolean events) {
        return BrainClock.use(events ? BrainClock.Allowance.EVENTS : BrainClock.Allowance.EVERYDAY).items();
    }

    /** The dry run of an event instance (file id, for example {@code castlelib:herd_flight}) at a position: the lines it prints. */
    public static String[] dryRun(ServerLevel level, String eventId, double x, double y, double z) {
        var named = dev.movingcastle.castlelib.world.brain.event.EventTables.get(ResourceLocation.parse(eventId));
        if (named == null) {
            return new String[] {"no event instance " + eventId};
        }
        return dev.movingcastle.castlelib.world.brain.event.EventRunner.dryRun(level, named, new net.minecraft.world.phys.Vec3(x, y, z))
                .toArray(new String[0]);
    }

    public static boolean isKept(Mob mob) {
        return KeptAnimals.isKept(mob);
    }

    /**
     * Builds a group of {@code heads} animals with no live members and calls every public method of the group, the ledger item
     * and the kinds registry on it. Returns a one-line summary; any exception reaches the caller.
     */
    public static String groupSmoke(String entityTypeId, int x, int y, int z, int heads) {
        var type = BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(entityTypeId));
        GroupRecord g = GroupRecord.bodiless(type, new BlockPos(x, y, z), heads);
        GroupRecord moved = g.withAnchor(new BlockPos(x + 1, y, z)).withHeadCount(heads + 1);
        GroupRecord with = g.withMember(7);
        GroupRecord back = with.withoutMember(7);
        GroupRecord none = g.withMembers(java.util.Set.of());
        LedgerItem item = g.toLedgerItem();
        boolean known = LedgerKinds.isKnown(item.kind());
        return "bodiless=" + g.isBodiless() + " live=" + g.liveCount() + " bodilessHeads=" + g.bodilessHeads()
                + " effective=" + g.effectiveHeads() + " member7=" + g.hasMember(7) + " movedHeads=" + moved.headCount()
                + " withLive=" + with.liveCount() + " backBodiless=" + back.isBodiless() + " noneBodiless=" + none.isBodiless()
                + " kind=" + item.kind() + " known=" + known + " key=" + item.key() + " stateHeads=" + item.state().getInt("heads")
                + " text=" + g.describe();
    }

    // ---- part 1r: reservations ----

    /** The id of the newest group a flight issued, or 0. */
    public static long lastGroupId() {
        GroupRecord g = dev.movingcastle.castlelib.world.brain.event.EventRunner.lastGroup();
        return g == null ? 0L : g.id();
    }

    /** The state code of the newest flight group, or -1. */
    public static int lastGroupStateCode() {
        GroupRecord g = dev.movingcastle.castlelib.world.brain.event.EventRunner.lastGroup();
        return g == null ? -1 : g.state().code();
    }

    /** How many members of the newest flight group have a UUID beside their id, and how many members it has. */
    public static int[] lastGroupUuids() {
        GroupRecord g = dev.movingcastle.castlelib.world.brain.event.EventRunner.lastGroup();
        return g == null ? new int[] {-1, -1} : new int[] {g.memberUuids().size(), g.liveCount()};
    }

    /** The ledger key and the ledger id of the newest flight group (the key is the id in hex). */
    public static String lastGroupKey() {
        GroupRecord g = dev.movingcastle.castlelib.world.brain.event.EventRunner.lastGroup();
        return g == null ? "" : g.toLedgerItem().key();
    }

    /** The level's next group id, issued now (moves the saved counter). */
    public static long issueGroupId(ServerLevel level) {
        return WorldBrainSaved.of(level).nextGroupId();
    }

    /**
     * Writes a fresh saved-data object after {@code issued} ids, reads it back and returns
     * {@code {version written, version read, next id before saving, next id after reading, dirty after reading}}.
     */
    public static long[] savedRoundTrip(ServerLevel level, int issued) {
        WorldBrainSaved s = new WorldBrainSaved();
        for (int i = 0; i < issued; i++) {
            s.nextGroupId();
        }
        net.minecraft.nbt.CompoundTag tag = s.save(new net.minecraft.nbt.CompoundTag(), level.registryAccess());
        WorldBrainSaved back = WorldBrainSaved.load(tag, level.registryAccess());
        return new long[] {tag.getInt("version"), back.version(), s.peekNext(), back.peekNext(), back.isDirty() ? 1 : 0};
    }

    /** Whether a fresh level data object is marked dirty before any id is issued (it must not be). */
    public static boolean freshSavedIsDirty() {
        return new WorldBrainSaved().isDirty();
    }

    /** The fixed state codes as {@code NAME=code} lines. */
    public static String[] stateCodes() {
        List<String> out = new ArrayList<>();
        for (GroupState s : GroupState.values()) {
            out.add(s.name() + "=" + s.code());
        }
        return out.toArray(new String[0]);
    }

    /** The work class bindings as {@code id=allowance} lines, from the table. */
    public static String[] workClassBindings() {
        List<String> out = new ArrayList<>();
        for (WorkClass c : WorkClass.values()) {
            out.add(c.id() + "=" + c.allowance().name().toLowerCase(java.util.Locale.ROOT));
        }
        return out.toArray(new String[0]);
    }

    public static void markBrainAdded(java.util.UUID uuid) {
        BrainIndex.markBrainAdded(uuid);
    }

    public static boolean isMarkedBrainAdded(java.util.UUID uuid) {
        return BrainIndex.isMarkedBrainAdded(uuid);
    }

    public static long markedJoins() {
        return BrainIndex.markedJoins();
    }

    public static long loadedFromDiskJoins() {
        return BrainIndex.loadedFromDiskJoins();
    }

    /** Indexes an id with no entity behind it (as a cancelled join leaves it). */
    public static void injectStale(ServerLevel level, int id, long chunk) {
        BrainIndex.injectForTest(level, id, chunk, BrainMode.DIRECTED);
    }

    /** Test seam (lq-311 p2a5): indexes an id with no entity behind it, in the given mode ordinal (an add of an indexed id is a move). */
    public static void indexAdd(ServerLevel level, int id, long chunk, int modeOrdinal) {
        BrainIndex.injectForTest(level, id, chunk, BrainMode.values()[modeOrdinal]);
    }

    /** g4g: one full ghost-sweep pass at once. */
    public static void indexSweepNow(ServerLevel level) {
        BrainIndex.sweepNow(level);
    }

    public static long indexSweepDrops() {
        return BrainIndex.sweepDrops();
    }

    public static void indexLeave(ServerLevel level, int id) {
        BrainIndex.removeForTest(level, id);
    }

    /** Test seam: puts an id into a chunk's set only, as the old double add left a stale copy. */
    public static void indexPlantGhost(ServerLevel level, long chunk, int id) {
        BrainIndex.plantGhostForTest(level, chunk, id);
    }

    public static void indexDropStaleIn(ServerLevel level, long chunk, int id) {
        BrainIndex.dropStale(level, chunk, id);
    }

    public static long staleDropped() {
        return BrainIndex.staleDropped();
    }

    public static long payloadsSent() {
        return BrainPayloads.sent();
    }

    public static String payloadPrefix() {
        return BrainPayloads.PREFIX;
    }

    public static void addHerdEntry(ServerLevel level, long groupId, long chunk) {
        BrainIndex.addHerd(level, new BrainIndex.HerdEntry(groupId, chunk, java.util.OptionalInt.empty()));
    }

    public static void removeHerdEntry(ServerLevel level, long groupId) {
        BrainIndex.removeHerd(level, groupId);
    }

    public static long[] herdsIn(ServerLevel level, long chunk) {
        return BrainIndex.herdsIn(level, chunk);
    }

    public static int herdEntryCount(ServerLevel level) {
        return BrainIndex.herdEntryCount(level);
    }

    /** Whether the member stamp attachment is declared, and whether this entity carries one (it never should in phase 1). */
    public static boolean stampDeclared() {
        return BrainStamp.HERD_STAMP.get() != null;
    }

    public static boolean hasStamp(net.minecraft.world.entity.Entity entity) {
        return entity.hasData(BrainStamp.HERD_STAMP);
    }

    /** The alarm range in blocks the herd sampler uses for this mob: gait 0 walking, 1 sprinting, 2 sneaking. -1 when the herd event is off. */
    public static double alarmRange(Mob mob, int gait) {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.alarmRange(mob.getType(), gait);
    }

    /** The names of the mode entry's record components (a far field there would be a mistake: point 11). */
    public static String[] modeEntryFields() {
        List<String> out = new ArrayList<>();
        for (java.lang.reflect.RecordComponent c : ModeEntry.class.getRecordComponents()) {
            out.add(c.getName());
        }
        return out.toArray(new String[0]);
    }

    public static int chunkEventsQueued() {
        return ChunkEvents.size();
    }

    // ---- carcasses and scavengers (part 1d) ----

    /** A signal length in ticks for carcasses made from now on; -1 gives the data's. Cleared by {@link #resetEvents()}. */
    public static void setCarcassSignal(int ticks) {
        dev.movingcastle.castlelib.world.brain.event.Carcasses.setSignalOverride(ticks);
    }

    public static int carcassCount(ServerLevel level) {
        return dev.movingcastle.castlelib.world.brain.event.Carcasses.count(level);
    }

    public static long carcassesMade() {
        return dev.movingcastle.castlelib.world.brain.event.Carcasses.made();
    }

    /** Makes a carcass directly (no death, no event) from the vanilla instance's numbers; false when the instance is off. */
    public static boolean addCarcass(ServerLevel level, double x, double y, double z) {
        var named = dev.movingcastle.castlelib.world.brain.event.EventTables.firstEnabled(dev.movingcastle.castlelib.world.brain.event.ScavengerGatheringKind.ID);
        return named != null && dev.movingcastle.castlelib.world.brain.event.Carcasses.make(level, named.entry(),
                new net.minecraft.world.phys.Vec3(x, y, z), 1.0, null) != null;
    }

    /** One line per carcass in the chunk: ledger kind, key, mass, signal now, gathered, x y z. */
    public static String[] carcassesIn(ServerLevel level, long chunk) {
        List<String> out = new ArrayList<>();
        for (var c : dev.movingcastle.castlelib.world.brain.event.Carcasses.inChunk(level, chunk)) {
            var item = c.toLedgerItem(level.getGameTime());
            out.add(item.kind() + " " + item.key() + " " + c.mass + " " + c.signal(level.getGameTime()) + " " + c.gathered()
                    + " " + c.pos.x + " " + c.pos.y + " " + c.pos.z);
        }
        return out.toArray(new String[0]);
    }

    /** Drops the carcasses in a chunk as an unloading chunk would; how many went. */
    public static int dropCarcassChunk(ServerLevel level, long chunk) {
        return dev.movingcastle.castlelib.world.brain.event.Carcasses.dropChunk(level, chunk);
    }

    /** Items waiting (due or not) in the event upkeep class. */
    public static int upkeepPending() {
        return BrainClock.pending(WorkClass.EVENT_UPKEEP);
    }

    public static int scavengerGatheringsStarted() {
        return dev.movingcastle.castlelib.world.brain.event.EventRunner.started(dev.movingcastle.castlelib.world.brain.event.ScavengerGatheringKind.ID);
    }

    /** The ledger kinds known (the carcass kind is among them). */
    public static boolean carcassKindKnown() {
        return LedgerKinds.isKnown(LedgerKinds.CARCASS);
    }

    /** lq-330 p2b2 diagnosis, read-only: the order's heading, distance, speed, delay, the goal's request count and flightDone, and the navigation's state. */
    public static String orderDetail(Mob mob) {
        Order o = BrainOrders.current(mob);
        if (o == null) {
            return "no order";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("heading=").append(o.heading() == null ? "null" : Math.round(Math.toDegrees(Math.atan2(o.heading().z, o.heading().x))))
                .append("deg dist=").append(Math.round(o.amount() * 10) / 10.0).append(" speed=").append(o.speed())
                .append(" delay=").append(o.startDelay()).append(" expiry=").append(o.expiry());
        BrainGoal g = BrainOrders.goalOf(mob);
        try {
            if (g != null) {
                for (String f : new String[] {"requests", "flightDone"}) {
                    var fld = BrainGoal.class.getDeclaredField(f);
                    fld.setAccessible(true);
                    sb.append(' ').append(f).append('=').append(fld.get(g));
                }
            }
        } catch (ReflectiveOperationException e) {
            sb.append(" (fields unreadable)");
        }
        var nav = mob.getNavigation();
        sb.append(" navDone=").append(nav.isDone());
        var p = nav.getPath();
        if (p != null) {
            var end = p.getEndNode();
            sb.append(" pathNodes=").append(p.getNodeCount()).append(" pathIdx=").append(p.getNextNodeIndex()).append(" pathEnd=")
                    .append(end == null ? "null" : end.x + "," + end.y + "," + end.z).append(" reached=").append(p.canReach());
        } else {
            sb.append(" path=null");
        }
        sb.append(" onGround=").append(mob.onGround());
        return sb.toString();
    }

    /** lq-333 p2d: encodes an eye-shine payload and decodes it again; {@code [ids..., untilGameTime, on (0/1), maxLight]}. */
    public static long[] eyeShineRoundTrip(int[] ids, long until, boolean on, int maxLight) {
        io.netty.buffer.ByteBuf buf = io.netty.buffer.Unpooled.buffer();
        try {
            EyeShinePayload.STREAM_CODEC.encode(buf, new EyeShinePayload(ids, until, on, (byte) maxLight));
            EyeShinePayload back = EyeShinePayload.STREAM_CODEC.decode(buf);
            long[] out = new long[back.ids().length + 3];
            for (int i = 0; i < back.ids().length; i++) {
                out[i] = back.ids()[i];
            }
            out[back.ids().length] = back.untilGameTime();
            out[back.ids().length + 1] = back.on() ? 1L : 0L;
            out[back.ids().length + 2] = back.maxLight();
            return out;
        } finally {
            buf.release();
        }
    }

    // ---- PROVISIONAL(ga): group awareness (part 1) ----

    /** Overrides one group awareness TOML value (keys of the {@code groupAwareness} section). */
    public static void groupSet(String key, Object value) {
        WorldBrainConfig.gaSet(key, value);
    }

    /** Drops every group awareness override and forgets the last cast. */
    public static void groupReset() {
        WorldBrainConfig.gaReset();
        dev.movingcastle.castlelib.world.brain.event.GroupAwarenessKind.forget();
        GroupTargetHold.forget();
        BrainOrders.testTypes(null);
    }

    /** Puts an entity type (by id) into the group beside the tag, until the next {@code groupReset}. False when the id is unknown. */
    public static boolean groupAddType(String id) {
        java.util.Optional<net.minecraft.world.entity.EntityType<?>> t = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
                .getOptional(net.minecraft.resources.ResourceLocation.parse(id));
        t.ifPresent(BrainOrders::testTypes);
        return t.isPresent();
    }

    /** PROVISIONAL(ga) part 2: mobs holding a shared target right now. */
    public static int groupHolds() {
        return GroupTargetHold.holds();
    }

    /** Shares given since the last {@code groupReset}. */
    public static long groupShares() {
        return GroupTargetHold.shares();
    }

    /** Whether the mob's target was put there by a share since the last {@code groupReset}. */
    public static boolean groupShared(Mob mob) {
        return GroupTargetHold.setByShare(mob);
    }

    /** Whether the mob has a hold goal on its target selector. */
    public static boolean groupHasHold(Mob mob) {
        return GroupTargetHold.hasHold(mob);
    }

    /** Goal counts: {goalSelector goals, targetSelector goals}. */
    public static int[] groupGoalCounts(Mob mob) {
        return new int[] {mob.goalSelector.getAvailableGoals().size(), mob.targetSelector.getAvailableGoals().size()};
    }

    /** The last accepted blast cast, one row per member: id, cellX, cellY, cellZ, leader (1/0), startDelay, seen (1/0), threat in thousandths. */
    public static long[][] groupLastCast() {
        return dev.movingcastle.castlelib.world.brain.event.GroupAwarenessKind.lastCast();
    }

    /** Sight checks the last accepted blast cast spent. */
    public static int groupRays() {
        return dev.movingcastle.castlelib.world.brain.event.GroupAwarenessKind.lastRays();
    }

    /** Current order kind of the mob ("GO_TO", "STAY_NEAR"...), or "none". */
    public static String orderKind(Mob mob) {
        Order o = BrainOrders.current(mob);
        return o == null ? "none" : o.kind().name();
    }
}
