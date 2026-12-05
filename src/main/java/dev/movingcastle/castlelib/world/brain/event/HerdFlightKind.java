package dev.movingcastle.castlelib.world.brain.event;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.world.brain.BrainClock;
import dev.movingcastle.castlelib.world.brain.BrainIndex;
import dev.movingcastle.castlelib.world.brain.BrainOrders;
import dev.movingcastle.castlelib.world.brain.FlightMode;
import dev.movingcastle.castlelib.world.brain.GroupRecord;
import dev.movingcastle.castlelib.world.brain.GroupState;
import dev.movingcastle.castlelib.world.brain.KeptAnimals;
import dev.movingcastle.castlelib.world.brain.ModeEntry;
import dev.movingcastle.castlelib.world.brain.Order;
import dev.movingcastle.castlelib.world.brain.WorldBrainTables;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * Event 1, herd alarm and flight ({@code castlelib:herd_flight}). The cast is the directed, unkept animals of the alarmed one's
 * type (or sharing its {@code herd_with}) within the cast radius, found through the index's chunk lists, never a world query.
 * The act gives each a FLEE_FROM order with a start delay that grows with its distance from the cause plus a spread from its
 * id; the heading follows the type's flight mode (SCATTER: each its own wide heading; RUN and, for now, BUNCH_DEFEND: one
 * heading away from the cause with a small spread). All numbers are in the instance file ({@code events/herd_flight.json},
 * every one provisional).
 */
public final class HerdFlightKind implements EventKind {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "herd_flight");
    /** PROVISIONAL(wb-19): members given an order per act run (one run without a path request stays under 50 us). */
    static final int ACT_SLICE = 2;
    private static final int NOTE_LIMIT = 12;

    /** Entity id -> game tick until which that animal is in its herd's flight cooldown (PROVISIONAL(wb-12): 30 s, in the instance data). */
    private static final Int2LongOpenHashMap COOLDOWN_UNTIL = new Int2LongOpenHashMap();

    static {
        // lq-311 p2a5: load the key-set and iterator classes the cooldown prune uses now, at server start, not in the first cast
        new Int2LongOpenHashMap().keySet().iterator();
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }

    static void resetCooldowns() {
        COOLDOWN_UNTIL.clear();
        repicks = 0;
    }

    /** Causes whose caller {@link #refine} changed since the last reset (tests). */
    private static int repicks;
    /** Most ids {@link #refine} looks at. */
    private static final int REFINE_ID_LIMIT = 64;

    public static int repicks() {
        return repicks;
    }

    /**
     * lq-439 part 1: for a sighted threat the caller is the animal that would notice it first: the lowest horizontal distance to the
     * threat divided by the animal's own walk alarm range (the gait factor is the same for every type). A tie goes to the smaller id,
     * whoever was sampled. No lambda or method reference: it runs inside a work item.
     */
    @Override
    public EventCause refine(ServerLevel level, EventEntry entry, EventCause cause) {
        long s0 = cause.kind() == EventCause.Kind.SIGHT && BrainClock.stageTiming() ? BrainClock.stageClock() : 0L;
        EventCause out = refineInner(level, entry, cause);
        if (s0 != 0L) {
            BrainClock.recordSub(BrainClock.Stage.SAMPLE_REPICK, s0);
        }
        return out;
    }

    private EventCause refineInner(ServerLevel level, EventEntry entry, EventCause cause) {
        if (cause.kind() != EventCause.Kind.SIGHT || !(level.getEntity(cause.alarmedId()) instanceof Mob sampled)) {
            return cause;
        }
        double sx = sampled.getX() - cause.pos().x;
        double sz = sampled.getZ() - cause.pos().z;
        double sampledRange = HerdSampler.walkRange(entry, sampled.getType());
        if (sampledRange <= 0.0) {
            return cause;
        }
        double bestScore = Math.sqrt(sx * sx + sz * sz) / sampledRange;
        int bestId = sampled.getId();
        net.minecraft.tags.TagKey<EntityType<?>> threat = entry.roleTag("threat");
        long now = level.getGameTime();
        long chunk = ChunkPos.asLong(sampled.blockPosition());
        int cx = ChunkPos.getX(chunk);
        int cz = ChunkPos.getZ(chunk);
        int looked = 0;
        for (int dx = -1; dx <= 1 && looked < REFINE_ID_LIMIT; dx++) {
            for (int dz = -1; dz <= 1 && looked < REFINE_ID_LIMIT; dz++) {
                int[] ids = BrainIndex.snapshotIn(level, ChunkPos.asLong(cx + dx, cz + dz));
                for (int i = 0; i < ids.length && looked < REFINE_ID_LIMIT; i++) {
                    looked++;
                    int id = ids[i];
                    if (id == bestId && id == sampled.getId()) {
                        continue;
                    }
                    if (!(level.getEntity(id) instanceof Mob m) || !m.isAlive() || !BrainOrders.accepts(m)) {
                        continue;
                    }
                    if ((threat != null && m.getType().is(threat)) || onCooldown(id, now) || !level.isPositionEntityTicking(m.blockPosition())) {
                        continue;
                    }
                    double range = HerdSampler.walkRange(entry, m.getType());
                    if (range <= 0.0) {
                        continue;
                    }
                    double mx = m.getX() - cause.pos().x;
                    double mz = m.getZ() - cause.pos().z;
                    double score = Math.sqrt(mx * mx + mz * mz) / range;
                    if (score < bestScore || (score == bestScore && id < bestId)) {
                        bestScore = score;
                        bestId = id;
                    }
                }
            }
        }
        if (bestId == cause.alarmedId()) {
            return cause;
        }
        repicks++;
        return new EventCause(cause.pos(), bestId, cause.why(), cause.kind());
    }

    /** Whether the animal fled within the herd cooldown. */
    public static boolean onCooldown(int entityId, long gameTime) {
        return COOLDOWN_UNTIL.getOrDefault(entityId, 0L) > gameTime;
    }

    @Nullable
    @Override
    public EventCause causeAt(ServerLevel level, EventEntry entry, Vec3 pos) {
        BlockPos at = BlockPos.containing(pos);
        long chunk = ChunkPos.asLong(at);
        int cx = ChunkPos.getX(chunk);
        int cz = ChunkPos.getZ(chunk);
        IntArrayList ids = new IntArrayList();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BrainIndex.forEachIn(level, ChunkPos.asLong(cx + dx, cz + dz), ids::add);
            }
        }
        Mob best = null;
        double bestD = 8.0 * 8.0;
        for (int i = 0; i < ids.size(); i++) {
            if (level.getEntity(ids.getInt(i)) instanceof Mob m && BrainOrders.accepts(m)) {
                double d = m.position().distanceToSqr(pos);
                if (d <= bestD) {
                    bestD = d;
                    best = m;
                }
            }
        }
        return best == null ? null : new EventCause(pos, best.getId(), "dry run: the nearest herd animal is the alarmed one", EventCause.Kind.DRY_RUN);
    }

    @Override
    public CastJob beginCast(ServerLevel level, EventEntry entry, EventCause cause) {
        List<String> notes = new ArrayList<>();
        if (!(level.getEntity(cause.alarmedId()) instanceof Mob alarmed) || alarmed.isRemoved()) {
            notes.add("the alarmed animal is gone");
            return new HerdCast(level, entry, null, new EventCast(List.of(), null, notes));
        }
        if (!BrainOrders.accepts(alarmed)) {
            notes.add(KeptAnimals.isKept(alarmed) ? "the alarmed animal is a kept animal"
                    : "the alarmed animal is not a directed type or the brain is off here");
            return new HerdCast(level, entry, null, new EventCast(List.of(), null, notes));
        }
        return new HerdCast(level, entry, alarmed, null);
    }

    /** The herd cast in slices: the checks run in index order, the finish sorts by id so the result is the same as one pass. */
    private static final class HerdCast extends StagedCast {
        private final Mob alarmed;
        private final EntityType<?> type;
        private final Optional<ResourceLocation> herdWith;
        private final double radius;
        private final int maxMembers;
        private final long now;
        /** The passing ids with the smallest values, sorted, at most maxMembers (lq-311 p2a3: the finish never sorts a crowd). */
        private final int[] keptIds;
        private final EntityType<?>[] keptTypes;
        private int keptCount;
        private final NoteKeeper noteKeeper = new NoteKeeper(NOTE_LIMIT);
        private final String largerReason;
        private int phase;
        private List<Integer> members;
        private Set<Integer> live;
        private java.util.Map<Integer, java.util.UUID> uuids;

        HerdCast(ServerLevel level, EventEntry entry, @Nullable Mob alarmed, @Nullable EventCast early) {
            super(level, alarmed == null ? 0 : alarmed.chunkPosition().x, alarmed == null ? 0 : alarmed.chunkPosition().z,
                    (int) Math.ceil(entry.num("cast_radius", 16.0) / 16.0), early);
            this.alarmed = alarmed;
            this.type = alarmed == null ? null : alarmed.getType();
            this.herdWith = alarmed == null ? Optional.empty() : herdWithOf(type);
            this.radius = entry.num("cast_radius", 16.0);
            this.maxMembers = (int) entry.num("max_members", 32.0);
            this.now = level.getGameTime();
            // lq-333 p2a7: a StringBuilder, not a string join (an invokedynamic site) inside a work item
            this.largerReason = new StringBuilder("herd larger than ").append(maxMembers).toString();
            this.keptIds = new int[Math.max(0, maxMembers)];
            this.keptTypes = new EntityType<?>[Math.max(0, maxMembers)];
        }

        @Override
        void check(int id) {
            Entity found = level.getEntity(id);
            if (found == null || found.isRemoved()) {
                // lq-311 p2a3: the collect no longer purges; the stale id is dropped from the index here
                BrainIndex.dropStale(level, id);
                return;
            }
            if (!(found instanceof Mob m)) {
                return;
            }
            if (!sameHerd(type, herdWith, m.getType()) || m.distanceToSqr(alarmed) > radius * radius) {
                return;
            }
            String left = null;
            if (!BrainOrders.accepts(m)) {
                left = KeptAnimals.isKept(m) ? "kept animal" : "not directed";
            } else if (onCooldown(id, now)) {
                left = "fled within the herd cooldown";
            } else if (!level.isPositionEntityTicking(m.blockPosition())) {
                left = "not in an entity-ticking chunk";
            }
            if (left != null) {
                noteKeeper.add(id, m.getType(), left);
                return;
            }
            // lq-311 p2a3: keep only the maxMembers smallest passing ids (sorted); the rest are noted now, with the type at hand
            if (keptCount == maxMembers && (maxMembers == 0 || id >= keptIds[maxMembers - 1])) {
                noteKeeper.add(id, m.getType(), largerReason);
                return;
            }
            int at = keptCount;
            if (keptCount == maxMembers) {
                noteKeeper.add(keptIds[maxMembers - 1], keptTypes[maxMembers - 1], largerReason);
                at = maxMembers - 1;
            } else {
                keptCount++;
            }
            while (at > 0 && keptIds[at - 1] > id) {
                keptIds[at] = keptIds[at - 1];
                keptTypes[at] = keptTypes[at - 1];
                at--;
            }
            keptIds[at] = id;
            keptTypes[at] = m.getType();
        }

        /** Three small runs: select and sort, drop the gone and collect the ids and UUIDs, build the group record. */
        @Override
        @Nullable
        EventCast finishStep() {
            long s0 = BrainClock.stageTiming() ? BrainClock.stageClock() : 0L;
            int ph = phase;
            EventCast out = finishPhase();
            if (ph < 2) {
                BrainClock.recordSub(ph == 0 ? BrainClock.Stage.FIN_SORT : BrainClock.Stage.FIN_LOOKUP, s0);
            }
            return out;
        }

        @Nullable
        private EventCast finishPhase() {
            switch (phase++) {
                case 0 -> {
                    // already the smallest ids in order; the others were noted by the checks
                    members = new ArrayList<>(keptCount);
                    for (int i = 0; i < keptCount; i++) {
                        members.add(keptIds[i]);
                    }
                    return null;
                }
                case 1 -> {
                    // an animal can go between the check and now; drop those
                    for (java.util.Iterator<Integer> it = members.iterator(); it.hasNext();) {
                        if (!(level.getEntity(it.next()) instanceof Mob m) || m.isRemoved()) {
                            it.remove();
                        }
                    }
                    if (members.isEmpty()) {
                        return new EventCast(List.of(), null, noteKeeper);
                    }
                    live = new HashSet<>(members);
                    uuids = new java.util.HashMap<>();
                    for (int id : members) {
                        uuids.put(id, level.getEntity(id).getUUID());
                    }
                    return null;
                }
                default -> {
                    // id 0: not issued yet (the cast changes nothing; the runner issues the id when the event starts)
                    long g0 = BrainClock.stageTiming() ? BrainClock.stageClock() : 0L;
                    GroupRecord group = GroupRecord.create(0L, type, alarmed.blockPosition(), members.size(), live, uuids);
                    BrainClock.recordSub(BrainClock.Stage.FIN_GROUP, g0);
                    g0 = BrainClock.stageTiming() ? BrainClock.stageClock() : 0L;
                    EventCast made = new EventCast(List.copyOf(members), group, noteKeeper);
                    BrainClock.recordSub(BrainClock.Stage.FIN_CAST, g0);
                    return made;
                }
            }
        }
    }

    private static boolean sameHerd(EntityType<?> type, Optional<ResourceLocation> herdWith, EntityType<?> other) {
        if (other == type) {
            return true;
        }
        if (herdWith.isEmpty()) {
            return false;
        }
        Optional<ResourceLocation> otherWith = herdWithOf(other);
        return otherWith.isPresent() && otherWith.get().equals(herdWith.get());
    }

    /** The type's {@code herd_with} tag, if its mode entry names one (no lambda or method reference: it runs in a work item). */
    private static Optional<ResourceLocation> herdWithOf(EntityType<?> type) {
        Optional<ModeEntry> e = WorldBrainTables.entryFor(type);
        return e.isPresent() ? e.get().herdWith() : Optional.empty();
    }

    @Override
    public void onStart(ServerLevel level, EventEntry entry, RunningEvent event) {
        long now = level.getGameTime();
        long until = now + (long) entry.num("herd_cooldown_ticks", 600.0);
        if (COOLDOWN_UNTIL.size() > 64) {
            // a plain loop: the lambda was linked (classes loaded, about 1 ms) the first time the map passed 64 (lq-311 p2a3)
            for (it.unimi.dsi.fastutil.ints.IntIterator keys = COOLDOWN_UNTIL.keySet().iterator(); keys.hasNext();) {
                if (COOLDOWN_UNTIL.get(keys.nextInt()) <= now) {
                    keys.remove();
                }
            }
        }
        for (int id : event.cast.members()) {
            COOLDOWN_UNTIL.put(id, until);
        }
    }

    @Override
    public void onAccept(ServerLevel level, EventEntry entry, EventCause cause) {
        // lq-333 p2c: the alarmed animal's call, startle and bolt do not wait for the cast: its own reaction is the first sight
        BrainTells.submitAlarm(level, entry, cause);
    }

    @Override
    public void tell(ServerLevel level, EventEntry entry, RunningEvent event) {
        // the alarmed animal's tell ran when the cause was accepted (onAccept); the herd's ripple is its own timing
    }

    @Override
    public int windowTicks(EventEntry entry) {
        return (int) entry.num("window_ticks", 2.0);
    }

    @Override
    public boolean act(ServerLevel level, EventEntry entry, RunningEvent ev) {
        if (BrainTells.actHeld(ev, level.getGameTime())) {
            return false;
        }
        List<Integer> members = ev.cast.members();
        boolean timed = BrainClock.stageTiming();
        if (!ev.baseSet) {
            // the heading is its own run: it reads every member's position once
            long p0 = timed ? System.nanoTime() : 0L;
            long k0 = timed ? BrainClock.stageClock() : 0L;
            ev.baseAngle = baseAngle(level, ev);
            prepareOrder(level, entry, ev);
            ev.baseSet = true;
            if (ev.group != null) {
                // the one state phase 1 sets: the herd is fleeing (nothing else reads it yet)
                ev.group = ev.group.withState(GroupState.FLEEING).withHeading((float) Math.toDegrees(ev.baseAngle));
                EventRunner.noteGroup(ev.group);
            }
            if (timed) {
                BrainClock.recordStage(BrainClock.Stage.ACT_PREP, System.nanoTime() - p0, k0);
            }
            return false;
        }
        double fleeMin = entry.num("flee_min", 20.0);
        double fleeMax = Math.max(fleeMin, entry.num("flee_max", 40.0));
        int orderTicks = (int) entry.num("order_ticks", 200.0);
        int end = Math.min(members.size(), ev.cursor + ACT_SLICE);
        long now = level.getGameTime();
        for (; ev.cursor < end; ev.cursor++) {
            long m0 = timed ? System.nanoTime() : 0L;
            long k1 = timed ? BrainClock.stageClock() : 0L;
            int id = ev.actIds[ev.cursor];
            long s0 = timed ? BrainClock.stageClock() : 0L;
            if (!(level.getEntity(id) instanceof Mob m) || !BrainOrders.accepts(m)) {
                continue;
            }
            if (timed) {
                BrainClock.recordSub(BrainClock.Stage.MEM_LOOKUP, s0);
                s0 = BrainClock.stageClock();
            }
            Optional<ModeEntry> me = WorldBrainTables.entryFor(m.getType());
            FlightMode mode = me.isPresent() && me.get().flightMode().isPresent() ? me.get().flightMode().get() : FlightMode.RUN;
            if (timed) {
                BrainClock.recordSub(BrainClock.Stage.MEM_ENTRY, s0);
                s0 = BrainClock.stageClock();
            }
            double offsetDeg = (frac(id, 1) * 2.0 - 1.0) * (mode == FlightMode.SCATTER
                    ? entry.num("scatter_spread_deg", 150.0) : entry.num("run_spread_deg", 15.0));
            double angle = ev.baseAngle + Math.toRadians(offsetDeg);
            Vec3 heading = new Vec3(Math.cos(angle), 0.0, Math.sin(angle));
            double distance = fleeMin + frac(id, 2) * (fleeMax - fleeMin);
            // lq-333 p2a7 (PROVISIONAL(wb-5)): the designed delay counts from the cause, not from when this run got to the animal
            int delay = ev.delayFromCause(ev.actDelays[ev.cursor], now);
            ResourceLocation typeId = BuiltInRegistries.ENTITY_TYPE.getKey(m.getType());
            String speedKey = new StringBuilder("speed/").append(typeId).toString();
            double speed;
            if (entry.numbers().containsKey(speedKey)) {
                speed = entry.num(speedKey, 1.3);
            } else if (me.isPresent() && me.get().fleeSpeed().isPresent()) {
                speed = me.get().fleeSpeed().get();
            } else {
                speed = entry.num("speed/default", 1.3);
            }
            if (timed) {
                BrainClock.recordSub(BrainClock.Stage.MEM_HEAD, s0);
            }
            // lq-333 p2c: the alarmed animal's flight follows its startle (a running WATCH hands over to it)
            BrainOrders.giveAfterWatch(m, Order.fleeFrom(ev.cause.pos(), distance, heading, speed, delay, delay + orderTicks));
            if (timed) {
                BrainClock.recordStage(BrainClock.Stage.ACT_MEMBER, System.nanoTime() - m0, k1);
            }
        }
        return ev.cursor >= members.size();
    }

    /**
     * lq-333 p2a7: the designed start delay of every member (distance from the cause plus the id spread, delay_min..delay_max), read
     * once where the positions are already read, with the members put in order of it, smallest first (ties by cast order), so the
     * animals nearest the cause are ordered first. Insertion sort over at most max_members entries.
     */
    private static void prepareOrder(ServerLevel level, EventEntry entry, RunningEvent ev) {
        List<Integer> members = ev.cast.members();
        double delayMin = entry.num("delay_min", 4.0);
        double delayMax = Math.max(delayMin, entry.num("delay_max", 30.0));
        double perBlock = entry.num("delay_per_block", 1.0);
        double spread = entry.num("delay_spread", 10.0);
        int n = members.size();
        int[] ids = new int[n];
        int[] delays = new int[n];
        for (int i = 0; i < n; i++) {
            int id = members.get(i);
            int delay = Integer.MAX_VALUE;
            Entity e = level.getEntity(id);
            if (e != null) {
                double away = Math.sqrt(horizontalSqr(e.position(), ev.cause.pos()));
                delay = (int) Math.round(Math.max(delayMin, Math.min(delayMax, delayMin + away * perBlock + frac(id, 3) * spread)));
            }
            int at = i;
            while (at > 0 && delays[at - 1] > delay) {
                ids[at] = ids[at - 1];
                delays[at] = delays[at - 1];
                at--;
            }
            ids[at] = id;
            delays[at] = delay;
        }
        ev.actIds = ids;
        ev.actDelays = delays;
    }

    /** One heading for the herd: from the cause through the herd's middle; a heading from the alarmed id when they coincide. */
    private static double baseAngle(ServerLevel level, RunningEvent ev) {
        double sx = 0.0;
        double sz = 0.0;
        int n = 0;
        for (int id : ev.cast.members()) {
            Entity e = level.getEntity(id);
            if (e != null) {
                sx += e.getX();
                sz += e.getZ();
                n++;
            }
        }
        if (n > 0) {
            double dx = sx / n - ev.cause.pos().x;
            double dz = sz / n - ev.cause.pos().z;
            if (dx * dx + dz * dz >= 1.0) {
                return Math.atan2(dz, dx);
            }
        }
        return frac(ev.cause.alarmedId(), 4) * Math.PI * 2.0;
    }

    private static double horizontalSqr(Vec3 a, Vec3 b) {
        double dx = a.x - b.x;
        double dz = a.z - b.z;
        return dx * dx + dz * dz;
    }

    /** A value in [0, 1) from an entity id and a salt: the same each time, so a herd's spread is not a dice roll per tick. */
    static double frac(int id, int salt) {
        long h = (id + 1L) * 0x9E3779B97F4A7C15L + salt * 0xD1B54A32D192ED03L;
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (h >>> 11) / (double) (1L << 53);
    }
}
