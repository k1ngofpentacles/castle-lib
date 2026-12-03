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

    @Override
    public ResourceLocation id() {
        return ID;
    }

    static void resetCooldowns() {
        COOLDOWN_UNTIL.clear();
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
        return best == null ? null : new EventCause(pos, best.getId(), "dry run: the nearest herd animal is the alarmed one");
    }

    @Override
    public CastJob beginCast(ServerLevel level, EventEntry entry, EventCause cause) {
        List<String> notes = new ArrayList<>();
        if (!(level.getEntity(cause.alarmedId()) instanceof Mob alarmed) || alarmed.isRemoved()) {
            notes.add("the alarmed animal is gone");
            return new HerdCast(level, entry, null, new EventCast(List.of(), null, notes));
        }
        if (!BrainOrders.accepts(alarmed)) {
            notes.add("the alarmed animal is " + (KeptAnimals.isKept(alarmed) ? "a kept animal" : "not a directed type or the brain is off here"));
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
        private final IntArrayList passing = new IntArrayList();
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
            this.herdWith = alarmed == null ? Optional.empty() : WorldBrainTables.entryFor(type).flatMap(ModeEntry::herdWith);
            this.radius = entry.num("cast_radius", 16.0);
            this.maxMembers = (int) entry.num("max_members", 32.0);
            this.now = level.getGameTime();
            this.largerReason = "herd larger than " + maxMembers;
        }

        @Override
        void check(int id) {
            if (!(level.getEntity(id) instanceof Mob m) || m.isRemoved()) {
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
            if (left == null) {
                passing.add(id);
            } else {
                noteKeeper.add(id, m.getType(), left);
            }
        }

        /** Three small runs: select and sort, drop the gone and collect the ids and UUIDs, build the group record. */
        @Override
        @Nullable
        EventCast finishStep() {
            switch (phase++) {
                case 0 -> {
                    passing.sort(null);
                    members = new ArrayList<>(Math.min(passing.size(), maxMembers));
                    for (int i = 0; i < passing.size(); i++) {
                        int id = passing.getInt(i);
                        if (members.size() < maxMembers) {
                            members.add(id);
                        } else {
                            Entity e = level.getEntity(id);
                            noteKeeper.add(id, e == null ? type : e.getType(), largerReason);
                        }
                    }
                    return null;
                }
                case 1 -> {
                    // an animal can go between the check and now; drop those
                    members.removeIf(id -> !(level.getEntity(id) instanceof Mob m) || m.isRemoved());
                    if (members.isEmpty()) {
                        return new EventCast(List.of(), null, noteKeeper.texts());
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
                    GroupRecord group = GroupRecord.create(0L, type, alarmed.blockPosition(), members.size(), live, uuids);
                    return new EventCast(List.copyOf(members), group, noteKeeper.texts());
                }
            }
        }
    }

    private static boolean sameHerd(EntityType<?> type, Optional<ResourceLocation> herdWith, EntityType<?> other) {
        if (other == type) {
            return true;
        }
        return herdWith.isPresent() && WorldBrainTables.entryFor(other).flatMap(ModeEntry::herdWith).filter(herdWith.get()::equals).isPresent();
    }

    @Override
    public void onStart(ServerLevel level, EventEntry entry, RunningEvent event) {
        long now = level.getGameTime();
        long until = now + (long) entry.num("herd_cooldown_ticks", 600.0);
        if (COOLDOWN_UNTIL.size() > 64) {
            COOLDOWN_UNTIL.values().removeIf(v -> v <= now);
        }
        for (int id : event.cast.members()) {
            COOLDOWN_UNTIL.put(id, until);
        }
    }

    @Override
    public void tell(ServerLevel level, EventEntry entry, RunningEvent event) {
        GroupRecord g = event.cast.group();
        BrainTells.alarm(level, BlockPos.containing(event.cause.pos()), g == null ? EntityType.COW : g.type());
    }

    @Override
    public int windowTicks(EventEntry entry) {
        return (int) entry.num("window_ticks", 2.0);
    }

    @Override
    public boolean act(ServerLevel level, EventEntry entry, RunningEvent ev) {
        List<Integer> members = ev.cast.members();
        boolean timed = BrainClock.stageTiming();
        if (!ev.baseSet) {
            // the heading is its own run: it reads every member's position once
            long p0 = timed ? System.nanoTime() : 0L;
            ev.baseAngle = baseAngle(level, ev);
            ev.baseSet = true;
            if (ev.group != null) {
                // the one state phase 1 sets: the herd is fleeing (nothing else reads it yet)
                ev.group = ev.group.withState(GroupState.FLEEING).withHeading((float) Math.toDegrees(ev.baseAngle));
                EventRunner.noteGroup(ev.group);
            }
            if (timed) {
                BrainClock.recordStage(BrainClock.Stage.ACT_PREP, System.nanoTime() - p0);
            }
            return false;
        }
        double fleeMin = entry.num("flee_min", 20.0);
        double fleeMax = Math.max(fleeMin, entry.num("flee_max", 40.0));
        double delayMin = entry.num("delay_min", 4.0);
        double delayMax = Math.max(delayMin, entry.num("delay_max", 30.0));
        double perBlock = entry.num("delay_per_block", 1.0);
        double spread = entry.num("delay_spread", 10.0);
        int orderTicks = (int) entry.num("order_ticks", 200.0);
        int end = Math.min(members.size(), ev.cursor + ACT_SLICE);
        for (; ev.cursor < end; ev.cursor++) {
            long m0 = timed ? System.nanoTime() : 0L;
            int id = members.get(ev.cursor);
            if (!(level.getEntity(id) instanceof Mob m) || !BrainOrders.accepts(m)) {
                continue;
            }
            Optional<ModeEntry> me = WorldBrainTables.entryFor(m.getType());
            FlightMode mode = me.flatMap(ModeEntry::flightMode).orElse(FlightMode.RUN);
            double offsetDeg = (frac(id, 1) * 2.0 - 1.0) * (mode == FlightMode.SCATTER
                    ? entry.num("scatter_spread_deg", 150.0) : entry.num("run_spread_deg", 15.0));
            double angle = ev.baseAngle + Math.toRadians(offsetDeg);
            Vec3 heading = new Vec3(Math.cos(angle), 0.0, Math.sin(angle));
            double distance = fleeMin + frac(id, 2) * (fleeMax - fleeMin);
            double away = Math.sqrt(horizontalSqr(m.position(), ev.cause.pos()));
            int delay = (int) Math.round(Math.max(delayMin, Math.min(delayMax, delayMin + away * perBlock + frac(id, 3) * spread)));
            ResourceLocation typeId = BuiltInRegistries.ENTITY_TYPE.getKey(m.getType());
            double speed = entry.numbers().containsKey("speed/" + typeId) ? entry.num("speed/" + typeId, 1.3)
                    : me.flatMap(ModeEntry::fleeSpeed).orElse(entry.num("speed/default", 1.3));
            BrainOrders.give(m, Order.fleeFrom(ev.cause.pos(), distance, heading, speed, delay, delay + orderTicks));
            if (timed) {
                BrainClock.recordStage(BrainClock.Stage.ACT_MEMBER, System.nanoTime() - m0);
            }
        }
        return ev.cursor >= members.size();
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
