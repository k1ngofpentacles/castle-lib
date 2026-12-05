package dev.movingcastle.castlelib.world.brain.event;

import dev.movingcastle.castlelib.world.brain.BrainClock;
import dev.movingcastle.castlelib.world.brain.GroupRecord;
import dev.movingcastle.castlelib.world.brain.WorkClass;
import dev.movingcastle.castlelib.world.brain.WorldBrain;
import dev.movingcastle.castlelib.world.brain.WorldBrainSaved;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * The event runner (design: event-runner). Picking: an event needs a cause, one event of a kind at a time within earshot, a
 * cooldown per region. Every accepted event is advanced stage by stage as work items of BrainClock's events queue: tell,
 * window, act, done. Near ring only: a kind casts only entities in entity-ticking chunks.
 */
public final class EventRunner {
    /** PROVISIONAL(wb-7): one event of a kind at a time within this many blocks. */
    public static final double EARSHOT = 48.0;
    /** PROVISIONAL(wb-8): the cooldown region is 256 blocks square (a shift of 8 bits); the length is the entry's cooldown_ticks. */
    public static final int REGION_SHIFT = 8;

    /** The cooldown's key: level, kind, the kind's guard key (the herd; null for a kind that has none) and the region. */
    private record RegionKey(ServerLevel level, ResourceLocation kind, @Nullable ResourceLocation key, long region) {
    }

    private static final List<RunningEvent> RUNNING = new ArrayList<>();
    private static final Map<RegionKey, Long> REGION_UNTIL = new HashMap<>();
    private static final Map<ResourceLocation, Integer> STARTED = new HashMap<>();
    private static Refusal lastRefusal;

    private EventRunner() {
    }

    public static void init() {
        EventKinds.register(new HerdFlightKind());
        EventKinds.register(new ScavengerGatheringKind());
        EventKinds.register(new GroupAwarenessKind());
        GroupAwarenessKind.init();
        HerdSampler.init();
        Carcasses.init();
    }

    /** Why a start was refused: a code and its numbers; the text is built only when read (lq-311 p2a5), never in a work item. */
    public static final class Refusal {
        enum Code { UNKNOWN_KIND, SWITCHED_OFF, INACTIVE, RUNNING, CASTING, COOLING, NOBODY }

        private final Code code;
        private final Object a;
        private final long n;

        private Refusal(Code code, Object a, long n) {
            this.code = code;
            this.a = a;
            this.n = n;
        }

        /** The words of the refusal. */
        public String text() {
            switch (code) {
                case UNKNOWN_KIND:
                    return "unknown event kind " + a;
                case SWITCHED_OFF:
                    return "the instance " + a + " is switched off";
                case INACTIVE:
                    return "the brain is not active on " + a;
                case RUNNING:
                    return "an event of kind " + a + " is already running within " + (int) EARSHOT + " blocks";
                case CASTING:
                    return "an event of kind " + a + " is already being cast within " + (int) EARSHOT + " blocks";
                case COOLING:
                    return "the region is cooling down for " + n + " more ticks";
                default: {
                    List<String> notes = ((EventCast) a).notes();
                    return "nobody to cast" + (notes.isEmpty() ? "" : ": " + notes.get(0));
                }
            }
        }

        @Override
        public String toString() {
            return text();
        }
    }

    /** Why an event could not start now, as text, or null. Changes nothing. */
    @Nullable
    public static String guard(ServerLevel level, EventTables.Named named, EventKind kind, Vec3 pos) {
        Refusal r = guard(level, named, kind, pos, null, null);
        return r == null ? null : r.text();
    }

    /** Whether an event with key {@code a} and one with key {@code b} are one party to the guard: a null key meets every key (the old guard by kind). */
    private static boolean sameParty(@Nullable ResourceLocation a, @Nullable ResourceLocation b) {
        return a == null || b == null || a.equals(b);
    }

    @Nullable
    private static Refusal guard(ServerLevel level, EventTables.Named named, EventKind kind, Vec3 pos, @Nullable ResourceLocation key,
            @Nullable Pending except) {
        if (!named.entry().enabled()) {
            return new Refusal(Refusal.Code.SWITCHED_OFF, named.id(), 0);
        }
        if (!WorldBrain.active(level)) {
            return new Refusal(Refusal.Code.INACTIVE, level.dimension().location(), 0);
        }
        for (RunningEvent r : RUNNING) {
            if (r.level == level && r.kind == kind && sameParty(r.guardKey, key) && r.cause.pos().distanceToSqr(pos) <= EARSHOT * EARSHOT) {
                return new Refusal(Refusal.Code.RUNNING, kind.id(), 0);
            }
        }
        for (Pending q : PENDING) {
            if (q != except && q.level == level && q.kind == kind && sameParty(q.guardKey, key)
                    && q.cause.pos().distanceToSqr(pos) <= EARSHOT * EARSHOT) {
                return new Refusal(Refusal.Code.CASTING, kind.id(), 0);
            }
        }
        Long until = REGION_UNTIL.get(regionKey(level, kind, key, pos));
        if (until != null && until > level.getGameTime()) {
            return new Refusal(Refusal.Code.COOLING, null, until - level.getGameTime());
        }
        return null;
    }

    private static RegionKey regionKey(ServerLevel level, EventKind kind, @Nullable ResourceLocation key, Vec3 pos) {
        BlockPos b = BlockPos.containing(pos);
        return new RegionKey(level, kind.id(), key, net.minecraft.world.level.ChunkPos.asLong(b.getX() >> REGION_SHIFT, b.getZ() >> REGION_SHIFT));
    }

    /**
     * Offers a cause to the first enabled instance of a kind. Cheap: only the guards run here (safe inside an event listener).
     * Returns null when the cause was accepted (its cast is queued on the events allowance), else the reason it was not.
     */
    @Nullable
    public static Refusal trigger(ServerLevel level, ResourceLocation kindId, EventCause cause) {
        EventTables.Named named = EventTables.firstEnabled(kindId);
        if (named == null) {
            return refuse(new Refusal(Refusal.Code.UNKNOWN_KIND, kindId, 0));
        }
        return start(level, named, cause);
    }

    /** A cast waiting for its slices: the guard counts it as an event of its kind at its cause. */
    private static final class Pending {
        final EventKind kind;
        final EventTables.Named named;
        final ServerLevel level;
        final EventCause cause;
        EventKind.CastJob job;
        /** The game tick the cause was accepted (lq-333 p2a7: start delays count from here). */
        final long queuedTick;
        /** World brain h1: the guard key of the cause (the herd), null when the kind has none or the animal was gone. */
        @Nullable
        final ResourceLocation guardKey;

        Pending(EventKind kind, EventTables.Named named, ServerLevel level, EventCause cause, @Nullable ResourceLocation guardKey) {
            this.guardKey = guardKey;
            this.kind = kind;
            this.named = named;
            this.level = level;
            this.cause = cause;
            this.queuedTick = level.getGameTime();
        }
    }

    private static final List<Pending> PENDING = new ArrayList<>();
    private static long castsQueued;

    /** Casts accepted since the last reset (tests: moves only when a trigger passed the guards). */
    public static long castsQueued() {
        return castsQueued;
    }

    /**
     * Accepts an event if the guards allow it and queues its cast as work on the events allowance (stage 1 collects, later runs
     * check, the last starts the event). Returns null when queued, else the reason (kept for the trace).
     */
    @Nullable
    public static Refusal start(ServerLevel level, EventTables.Named named, EventCause cause) {
        EventKind kind = EventKinds.get(named.entry().kind());
        if (kind == null) {
            return refuse(new Refusal(Refusal.Code.UNKNOWN_KIND, named.entry().kind(), 0));
        }
        ResourceLocation key = kind.guardKey(level, cause);
        Refusal blocked = guard(level, named, kind, cause.pos(), key, null);
        if (blocked != null) {
            return refuse(blocked);
        }
        cause = kind.refine(level, named.entry(), cause);
        Pending p = new Pending(kind, named, level, cause, key);
        PENDING.add(p);
        castsQueued++;
        BrainClock.traceMark("queued");
        BrainClock.submit(WorkClass.EVENT_CAST, new CastStage(p));
        kind.onAccept(level, named.entry(), cause);
        return null;
    }

    /** One slice of a queued cast; the run that finishes it starts the event. */
    private static final class CastStage implements BrainClock.WorkItem {
        private final Pending p;

        CastStage(Pending p) {
            this.p = p;
        }

        @Override
        public boolean run() {
            if (!PENDING.contains(p)) {
                return true;
            }
            if (!WorldBrain.active(p.level)) {
                PENDING.remove(p);
                return true;
            }
            BrainClock.traceMark(p.job == null ? "cast run (first, begins job)" : "cast run");
            if (p.job == null) {
                boolean timed = BrainClock.stageTiming();
                long t0 = timed ? System.nanoTime() : 0L;
                long k0 = timed ? BrainClock.stageClock() : 0L;
                p.job = p.kind.beginCast(p.level, p.named.entry(), p.cause);
                if (timed) {
                    BrainClock.recordStage(BrainClock.Stage.CAST_BEGIN, System.nanoTime() - t0, k0);
                }
            }
            if (!p.job.step()) {
                return false;
            }
            // lq-311 p2a8: the event start is its own item (the cast stays in PENDING, so the guard still counts it)
            BrainClock.submit(WorkClass.EVENT_CAST, new BeginStage(p));
            return true;
        }
    }

    /** The event start, one item after the cast's last step (lq-311 p2a8). */
    private static final class BeginStage implements BrainClock.WorkItem {
        private final Pending p;

        BeginStage(Pending p) {
            this.p = p;
        }

        @Override
        public boolean run() {
            if (!PENDING.contains(p)) {
                return true;
            }
            PENDING.remove(p);
            if (!WorldBrain.active(p.level)) {
                return true;
            }
            begin(p.level, p.named, p.kind, p.cause, p.job.result(), p);
            return true;
        }
    }

    /** The cast is done: re-check the guards (another cause may have started meanwhile) and start the event. */
    private static void begin(ServerLevel level, EventTables.Named named, EventKind kind, EventCause cause, EventCast cast, Pending self) {
        // lq-311 p2a3: while the stage clock is on, the start is four timed stages (START_GUARD, START_EVENT, START_ONSTART, START_SUBMIT)
        BrainClock.traceMark("begin");
        boolean timed = BrainClock.stageTiming();
        long t0 = timed ? System.nanoTime() : 0L;
        long k0 = timed ? BrainClock.stageClock() : 0L;
        ResourceLocation key = self != null ? self.guardKey : kind.guardKey(level, cause);
        Refusal blocked = guard(level, named, kind, cause.pos(), key, self);
        if (blocked == null && cast.isEmpty()) {
            blocked = new Refusal(Refusal.Code.NOBODY, cast, 0);
        }
        if (blocked != null) {
            refuse(blocked);
            if (timed) {
                BrainClock.recordStage(BrainClock.Stage.START_GUARD, System.nanoTime() - t0, k0);
            }
            return;
        }
        if (timed) {
            BrainClock.recordStage(BrainClock.Stage.START_GUARD, System.nanoTime() - t0, k0);
            t0 = System.nanoTime();
            k0 = BrainClock.stageClock();
        }
        RunningEvent ev = new RunningEvent(kind, named, level, cause, cast, self == null ? level.getGameTime() : self.queuedTick);
        ev.guardKey = key;
        if (ev.group != null) {
            // the group's id comes from the level's saved counter, after the event is accepted (a dry run issues none)
            ev.group = ev.group.withId(WorldBrainSaved.of(level).nextGroupId());
            noteGroup(ev.group);
        }
        if (timed) {
            BrainClock.recordStage(BrainClock.Stage.START_EVENT, System.nanoTime() - t0, k0);
            t0 = System.nanoTime();
            k0 = BrainClock.stageClock();
        }
        RUNNING.add(ev);
        // lq-333 p2a7: no method reference in a work item (it links a call site, about 1 ms the first time)
        Integer startedBefore = STARTED.get(kind.id());
        STARTED.put(kind.id(), startedBefore == null ? 1 : startedBefore + 1);
        long now = level.getGameTime();
        pruneRegions(now);
        REGION_UNTIL.put(regionKey(level, kind, key, cause.pos()), now +Math.max(0, named.entry().cooldownTicks()));
        if (timed) {
            // START_SUBMIT is the rest of the start in two runs: the registrations above and the submit below (onStart between)
            BrainClock.recordStage(BrainClock.Stage.START_SUBMIT, System.nanoTime() - t0, k0);
            t0 = System.nanoTime();
            k0 = BrainClock.stageClock();
        }
        kind.onStart(level, named.entry(), ev);
        if (timed) {
            BrainClock.recordStage(BrainClock.Stage.START_ONSTART, System.nanoTime() - t0, k0);
            t0 = System.nanoTime();
            k0 = BrainClock.stageClock();
        }
        BrainClock.submit(WorkClass.EVENT_UPKEEP, new Stage(ev, RunningEvent.Stage.TELL));
        if (timed) {
            BrainClock.recordStage(BrainClock.Stage.START_SUBMIT, System.nanoTime() - t0, k0);
        }
    }

    private static GroupRecord lastGroup;

    /** Remembers the newest group record of a running event (tests and the trace). */
    static void noteGroup(GroupRecord group) {
        lastGroup = group;
    }

    @Nullable
    public static GroupRecord lastGroup() {
        return lastGroup;
    }

    private static Refusal refuse(Refusal why) {
        lastRefusal = why;
        return why;
    }

    private static void pruneRegions(long now) {
        if (REGION_UNTIL.size() < 32) {
            return;
        }
        Iterator<Map.Entry<RegionKey, Long>> it = REGION_UNTIL.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getValue() <= now) {
                it.remove();
            }
        }
    }

    /** The dry run: who would be cast and which guard would block, as lines. Changes nothing. */
    public static List<String> dryRun(ServerLevel level, EventTables.Named named, Vec3 pos) {
        List<String> out = new ArrayList<>();
        EventKind kind = EventKinds.get(named.entry().kind());
        out.add("Dry run of " + named.id() + " (kind " + named.entry().kind() + ") at " + BlockPos.containing(pos).toShortString());
        if (kind == null) {
            out.add("  blocked: unknown event kind");
            return out;
        }
        String blocked = guard(level, named, kind, pos);
        out.add("  guard: " + (blocked == null ? "none would block it" : "BLOCKED, " + blocked));
        EventCause cause = kind.causeAt(level, named.entry(), pos);
        if (cause == null) {
            out.add("  cause: none (nothing near that spot could raise this event)");
            return out;
        }
        out.add("  cause: " + cause.why() + (cause.alarmedId() >= 0 ? ", alarmed #" + cause.alarmedId() : ""));
        EventCast cast = kind.cast(level, named.entry(), cause);
        out.add("  would cast " + cast.members().size() + (cast.group() == null ? "" : ": " + cast.group().describe()));
        for (int id : cast.members()) {
            var e = level.getEntity(id);
            out.add("    #" + id + (e == null ? "" : " " + net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType())
                    + " at " + e.blockPosition().toShortString()));
        }
        for (String n : cast.notes()) {
            out.add("    left out: " + n);
        }
        return out;
    }

    // ---- stages ----

    private static final class Stage implements BrainClock.WorkItem {
        private final RunningEvent ev;
        private final RunningEvent.Stage which;

        Stage(RunningEvent ev, RunningEvent.Stage which) {
            this.ev = ev;
            this.which = which;
        }

        @Override
        public boolean run() {
            ServerLevel level = ev.level;
            if (which != RunningEvent.Stage.DONE && !WorldBrain.active(level)) {
                finish(ev);
                return true;
            }
            ev.stage = which;
            if (BrainClock.eventTrace()) {
                BrainClock.traceMark(which == RunningEvent.Stage.WINDOW ? (waited ? "window due" : "window start") : which.name().toLowerCase());
            }
            switch (which) {
                case TELL -> {
                    ev.kind.tell(level, ev.entry(), ev);
                    BrainClock.submit(WorkClass.EVENT_UPKEEP, new Stage(ev, RunningEvent.Stage.WINDOW));
                    return true;
                }
                case WINDOW -> {
                    // the window: nothing happens for its length, then the act; the wait costs nothing until due
                    int window = Math.max(0, ev.kind.windowTicks(ev.entry()));
                    if (window > 0 && !waited) {
                        waited = true;
                        BrainClock.submitAt(WorkClass.EVENT_UPKEEP, level.getServer().getTickCount() + window, this);
                        return true;
                    }
                    BrainClock.submit(WorkClass.EVENT_CAST, new Stage(ev, RunningEvent.Stage.ACT));
                    return true;
                }
                case ACT -> {
                    if (!ev.kind.act(level, ev.entry(), ev)) {
                        return false;
                    }
                    BrainClock.submit(WorkClass.EVENT_UPKEEP, new Stage(ev, RunningEvent.Stage.DONE));
                    return true;
                }
                default -> {
                    finish(ev);
                    return true;
                }
            }
        }

        private boolean waited;
    }

    private static void finish(RunningEvent ev) {
        if (RUNNING.contains(ev)) {
            ev.kind.onEnd(ev.level, ev.entry(), ev);
        }
        RUNNING.remove(ev);
    }

    // ---- level unload, tests and commands ----

    public static void drop(ServerLevel level) {
        RUNNING.removeIf(r -> r.level == level);
        PENDING.removeIf(r -> r.level == level);
        REGION_UNTIL.keySet().removeIf(k -> k.level() == level);
        Carcasses.dropLevel(level);
        BrainTells.dropLevel(level);
    }

    public static int runningCount() {
        return RUNNING.size();
    }

    public static int started(ResourceLocation kind) {
        return STARTED.getOrDefault(kind, 0);
    }

    public static String lastRefusal() {
        return lastRefusal == null ? "" : lastRefusal.text();
    }

    /** Clears running events, cooldowns and counters (tests; queued stage items find their event gone and end). */
    public static void reset() {
        RUNNING.clear();
        PENDING.clear();
        castsQueued = 0;
        REGION_UNTIL.clear();
        STARTED.clear();
        lastRefusal = null;
        HerdFlightKind.resetMeters();
        BrainTells.resetForTest();
        Carcasses.reset();
        Carcasses.setSignalOverride(-1);
    }
}
