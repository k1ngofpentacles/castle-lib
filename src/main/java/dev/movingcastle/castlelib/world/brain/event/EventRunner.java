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

    private record RegionKey(ServerLevel level, ResourceLocation kind, long region) {
    }

    private static final List<RunningEvent> RUNNING = new ArrayList<>();
    private static final Map<RegionKey, Long> REGION_UNTIL = new HashMap<>();
    private static final Map<ResourceLocation, Integer> STARTED = new HashMap<>();
    private static String lastRefusal = "";

    private EventRunner() {
    }

    public static void init() {
        EventKinds.register(new HerdFlightKind());
        EventKinds.register(new ScavengerGatheringKind());
        HerdSampler.init();
        Carcasses.init();
    }

    /** Why an event could not start now, or null. Changes nothing. */
    @Nullable
    public static String guard(ServerLevel level, EventTables.Named named, EventKind kind, Vec3 pos) {
        return guard(level, named, kind, pos, null);
    }

    @Nullable
    private static String guard(ServerLevel level, EventTables.Named named, EventKind kind, Vec3 pos, @Nullable Pending except) {
        if (!named.entry().enabled()) {
            return "the instance " + named.id() + " is switched off";
        }
        if (!WorldBrain.active(level)) {
            return "the brain is not active on " + level.dimension().location();
        }
        for (RunningEvent r : RUNNING) {
            if (r.level == level && r.kind == kind && r.cause.pos().distanceToSqr(pos) <= EARSHOT * EARSHOT) {
                return "an event of kind " + kind.id() + " is already running within " + (int) EARSHOT + " blocks";
            }
        }
        for (Pending q : PENDING) {
            if (q != except && q.level == level && q.kind == kind && q.cause.pos().distanceToSqr(pos) <= EARSHOT * EARSHOT) {
                return "an event of kind " + kind.id() + " is already being cast within " + (int) EARSHOT + " blocks";
            }
        }
        Long until = REGION_UNTIL.get(regionKey(level, kind, pos));
        if (until != null && until > level.getGameTime()) {
            return "the region is cooling down for " + (until - level.getGameTime()) + " more ticks";
        }
        return null;
    }

    private static RegionKey regionKey(ServerLevel level, EventKind kind, Vec3 pos) {
        BlockPos b = BlockPos.containing(pos);
        return new RegionKey(level, kind.id(), net.minecraft.world.level.ChunkPos.asLong(b.getX() >> REGION_SHIFT, b.getZ() >> REGION_SHIFT));
    }

    /**
     * Offers a cause to the first enabled instance of a kind. Cheap: only the guards run here (safe inside an event listener).
     * Returns null when the cause was accepted (its cast is queued on the events allowance), else the reason it was not.
     */
    @Nullable
    public static String trigger(ServerLevel level, ResourceLocation kindId, EventCause cause) {
        EventTables.Named named = EventTables.firstEnabled(kindId);
        if (named == null) {
            return "no enabled instance of " + kindId;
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

        Pending(EventKind kind, EventTables.Named named, ServerLevel level, EventCause cause) {
            this.kind = kind;
            this.named = named;
            this.level = level;
            this.cause = cause;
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
    public static String start(ServerLevel level, EventTables.Named named, EventCause cause) {
        EventKind kind = EventKinds.get(named.entry().kind());
        if (kind == null) {
            return refuse("unknown event kind " + named.entry().kind());
        }
        String blocked = guard(level, named, kind, cause.pos(), null);
        if (blocked != null) {
            return refuse(blocked);
        }
        Pending p = new Pending(kind, named, level, cause);
        PENDING.add(p);
        castsQueued++;
        BrainClock.submit(WorkClass.EVENT_CAST, new CastStage(p));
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
            if (p.job == null) {
                p.job = p.kind.beginCast(p.level, p.named.entry(), p.cause);
            }
            if (!p.job.step()) {
                return false;
            }
            PENDING.remove(p);
            begin(p.level, p.named, p.kind, p.cause, p.job.result(), p);
            return true;
        }
    }

    /** The cast is done: re-check the guards (another cause may have started meanwhile) and start the event. */
    private static void begin(ServerLevel level, EventTables.Named named, EventKind kind, EventCause cause, EventCast cast, Pending self) {
        String blocked = guard(level, named, kind, cause.pos(), self);
        if (blocked != null) {
            refuse(blocked);
            return;
        }
        if (cast.isEmpty()) {
            refuse("nobody to cast" + (cast.notes().isEmpty() ? "" : ": " + cast.notes().get(0)));
            return;
        }
        RunningEvent ev = new RunningEvent(kind, named, level, cause, cast);
        if (ev.group != null) {
            // the group's id comes from the level's saved counter, after the event is accepted (a dry run issues none)
            ev.group = ev.group.withId(WorldBrainSaved.of(level).nextGroupId());
            noteGroup(ev.group);
        }
        RUNNING.add(ev);
        STARTED.merge(kind.id(), 1, Integer::sum);
        long now = level.getGameTime();
        pruneRegions(now);
        REGION_UNTIL.put(regionKey(level, kind, cause.pos()), now + Math.max(0, named.entry().cooldownTicks()));
        kind.onStart(level, named.entry(), ev);
        BrainClock.submit(WorkClass.EVENT_UPKEEP, new Stage(ev, RunningEvent.Stage.TELL));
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

    private static String refuse(String why) {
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
        RUNNING.remove(ev);
    }

    // ---- level unload, tests and commands ----

    public static void drop(ServerLevel level) {
        RUNNING.removeIf(r -> r.level == level);
        PENDING.removeIf(r -> r.level == level);
        REGION_UNTIL.keySet().removeIf(k -> k.level() == level);
        Carcasses.dropLevel(level);
    }

    public static int runningCount() {
        return RUNNING.size();
    }

    public static int started(ResourceLocation kind) {
        return STARTED.getOrDefault(kind, 0);
    }

    public static String lastRefusal() {
        return lastRefusal;
    }

    /** Clears running events, cooldowns and counters (tests; queued stage items find their event gone and end). */
    public static void reset() {
        RUNNING.clear();
        PENDING.clear();
        castsQueued = 0;
        REGION_UNTIL.clear();
        STARTED.clear();
        lastRefusal = "";
        HerdFlightKind.resetCooldowns();
        Carcasses.reset();
        Carcasses.setSignalOverride(-1);
    }
}
