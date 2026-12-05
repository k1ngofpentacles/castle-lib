package dev.movingcastle.castlelib.world.brain;

import it.unimi.dsi.fastutil.ints.Int2ByteOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.HashSet;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

/**
 * The derived index (RULING Q2): per server level, chunk -> ids of the entities whose type has a mode other than {@code none}.
 * In memory only, never saved, never built by scanning: it changes only on join, leave and a chunk-changing section crossing,
 * all on the server thread. Cleared when the level unloads. An entity that joined while the brain was off is not indexed.
 */
public final class BrainIndex {
    /** One level's index. */
    static final class LevelIndex {
        final Long2ObjectOpenHashMap<IntOpenHashSet> chunks = new Long2ObjectOpenHashMap<>();
        final Int2LongOpenHashMap where = new Int2LongOpenHashMap();
        final Int2ByteOpenHashMap modeOf = new Int2ByteOpenHashMap();
        final int[] byMode = new int[BrainMode.values().length];
        /** lq-439 part 4b: the indexed ids whose type is a predator, by chunk, and as one set. Always a subset of {@link #chunks}. */
        final Long2ObjectOpenHashMap<IntOpenHashSet> predChunks = new Long2ObjectOpenHashMap<>();
        final IntOpenHashSet predIds = new IntOpenHashSet();
        /** The roster epoch this predator index was built for; behind {@link #rosterEpoch} means it is rebuilt before it is read. */
        int predEpoch = -1;
        /**
         * The type of every indexed id. A rebuild reads types from here, never from {@code level.getEntity}: an animal that has moved
         * into a section nobody can access (an unloaded chunk) is out of the level's id lookup, and would lose its predator mark.
         */
        final it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<EntityType<?>> typeOf = new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>();

        /** g4g ghost sweep: a snapshot of the indexed ids, the next one to check, and whether a sweep item is queued. */
        IntArrayList sweepIds = new IntArrayList();
        int sweepNext;
        boolean sweepQueued;

        void predAdd(int id, long chunk) {
            predIds.add(id);
            predChunks.computeIfAbsent(chunk, c -> new IntOpenHashSet()).add(id);
        }

        void predRemoveFrom(long chunk, int id) {
            IntOpenHashSet set = predChunks.get(chunk);
            if (set != null) {
                set.remove(id);
                if (set.isEmpty()) {
                    predChunks.remove(chunk);
                }
            }
        }

        /** Rebuilds the predator index from the main one (a datapack or tag reload changed the predator types): one pass, rare. */
        void rebuildPred(ServerLevel level) {
            predChunks.clear();
            predIds.clear();
            Set<EntityType<?>> types = predatorTypes();
            for (it.unimi.dsi.fastutil.ints.Int2LongMap.Entry en : where.int2LongEntrySet()) {
                EntityType<?> t = typeOf.get(en.getIntKey());
                if (t != null && types.contains(t)) {
                    predAdd(en.getIntKey(), en.getLongValue());
                }
            }
            predEpoch = rosterEpoch;
        }

        /**
         * The parallel herd-only entries (far-fauna council, point 3): chunk -> group ids, and the entries by group id. Empty in
         * phase 1: nothing adds a herd yet. Kept apart so the entity-id sets above are never widened.
         */
        final Long2ObjectOpenHashMap<LongOpenHashSet> herdsByChunk = new Long2ObjectOpenHashMap<>();
        final Long2ObjectOpenHashMap<HerdEntry> herdEntries = new Long2ObjectOpenHashMap<>();

        void addHerd(HerdEntry e) {
            removeHerd(e.groupId());
            herdEntries.put(e.groupId(), e);
            herdsByChunk.computeIfAbsent(e.chunk(), c -> new LongOpenHashSet()).add(e.groupId());
        }

        void removeHerd(long groupId) {
            HerdEntry old = herdEntries.remove(groupId);
            if (old != null) {
                LongOpenHashSet set = herdsByChunk.get(old.chunk());
                if (set != null) {
                    set.remove(groupId);
                    if (set.isEmpty()) {
                        herdsByChunk.remove(old.chunk());
                    }
                }
            }
        }

        /** Drops the ids in this chunk whose entity is gone (a cancelling mod after our HIGHEST join, a missed leave). */
        void purge(ServerLevel level, long chunk) {
            IntOpenHashSet set = chunks.get(chunk);
            if (set == null) {
                return;
            }
            IntArrayList stale = null;
            // lq-311 p2a3: a primitive iterator (a for-each over the set boxes every id)
            for (it.unimi.dsi.fastutil.ints.IntIterator it = set.iterator(); it.hasNext();) {
                int id = it.nextInt();
                Entity e = level.getEntity(id);
                if (e == null || e.isRemoved()) {
                    if (stale == null) {
                        stale = new IntArrayList();
                    }
                    stale.add(id);
                }
            }
            if (stale != null) {
                for (int i = 0; i < stale.size(); i++) {
                    removeFrom(chunk, stale.getInt(i));
                }
                staleDropped += stale.size();
            }
        }

        /** Removes an id found in a chunk's set: out of that set even when {@code where} points elsewhere, then out of the index. */
        void removeFrom(long chunk, int id) {
            if (where.containsKey(id) && where.get(id) == chunk) {
                remove(id);
                return;
            }
            IntOpenHashSet set = chunks.get(chunk);
            if (set != null) {
                set.remove(id);
                dropIfEmpty(chunk, set);
            }
            if (predIds.contains(id)) {
                predRemoveFrom(chunk, id);
                if (!where.containsKey(id)) {
                    predIds.remove(id);
                }
            }
            remove(id);
        }

        void add(int id, long chunk, BrainMode mode, boolean predator) {
            if (where.containsKey(id)) {
                // lq-311 p2a5: an id already indexed is moved (same mode) or removed and added again (other mode): no copy stays behind
                doubleAdds++;
                if (modeOf.get(id) == (byte) mode.ordinal()) {
                    long from = where.get(id);
                    if (from == chunk) {
                        setFor(chunk).add(id);
                    } else {
                        move(id, chunk);
                    }
                    return;
                }
                remove(id);
            }
            where.put(id, chunk);
            modeOf.put(id, (byte) mode.ordinal());
            byMode[mode.ordinal()]++;
            setFor(chunk).add(id);
            if (predator) {
                predAdd(id, chunk);
            }
        }

        /** The chunk's set, taking an emptied one from the free list when the chunk has none (part 1f). */
        private IntOpenHashSet setFor(long chunk) {
            IntOpenHashSet set = chunks.get(chunk);
            if (set == null) {
                long t0 = timing ? System.nanoTime() : 0L;
                set = FREE_SETS.pollLast();
                if (set == null) {
                    set = new IntOpenHashSet();
                }
                chunks.put(chunk, set);
                if (timing) {
                    lifecycleNanos += System.nanoTime() - t0;
                    lifecycleOps++;
                }
            }
            return set;
        }

        /** Drops an emptied chunk set from the map and keeps it for the next chunk (at most {@link #FREE_SETS_CAP}). */
        private void dropIfEmpty(long chunk, IntOpenHashSet set) {
            if (set.isEmpty()) {
                long t0 = timing ? System.nanoTime() : 0L;
                chunks.remove(chunk);
                if (FREE_SETS.size() < FREE_SETS_CAP) {
                    FREE_SETS.addLast(set);
                }
                if (timing) {
                    lifecycleNanos += System.nanoTime() - t0;
                    lifecycleOps++;
                }
            }
        }

        void remove(int id) {
            if (!where.containsKey(id)) {
                return;
            }
            long chunk = where.remove(id);
            typeOf.remove(id);
            byMode[modeOf.remove(id)]--;
            if (predIds.remove(id)) {
                predRemoveFrom(chunk, id);
            }
            IntOpenHashSet set = chunks.get(chunk);
            if (set != null) {
                set.remove(id);
                dropIfEmpty(chunk, set);
            }
        }

        void move(int id, long to) {
            long from = where.get(id);
            if (from == to) {
                return;
            }
            IntOpenHashSet set = chunks.get(from);
            if (set != null) {
                set.remove(id);
                dropIfEmpty(from, set);
            }
            where.put(id, to);
            setFor(to).add(id);
            if (!predIds.isEmpty() && predIds.contains(id)) {
                predRemoveFrom(from, id);
                predAdd(id, to);
            }
        }

        int size() {
            return where.size();
        }
    }

    /** A herd-only index entry: the group id, its chunk and, when a member has a body, a reference to it. */
    public record HerdEntry(long groupId, long chunk, OptionalInt mobId) {
    }

    /** PROVISIONAL(wb-20): emptied chunk sets kept for reuse (server thread only; every set in it is empty). */
    static final int FREE_SETS_CAP = 64;
    private static final java.util.ArrayDeque<IntOpenHashSet> FREE_SETS = new java.util.ArrayDeque<>();
    /** Nanoseconds and count of chunk-set creations and removals inside timed crossings (the bench's split, part 1f). */
    private static long lifecycleNanos;
    private static long lifecycleOps;

    private static final Map<ServerLevel, LevelIndex> INDEXES = new ConcurrentHashMap<>();
    /**
     * The "brain added this" marker (point 6): UUIDs of animals the brain itself is about to add with {@code addFreshEntity}.
     * The join listener removes the marker on reading it and does not index the animal as a new wild one. Server thread only.
     */
    private static final Set<UUID> BRAIN_ADDED = new HashSet<>();
    private static long markedJoins;
    private static long loadedFromDiskJoins;
    private static long staleDropped;
    private static long doubleAdds;
    /** Section crossings that changed an indexed entity's chunk (kept always: one add). */
    private static long crossings;
    /** Nanoseconds spent in the crossing handler; counted only while {@link #timing} is on (debug and bench). */
    private static long crossingNanos;
    private static long timedCrossings;
    private static volatile boolean timing = Boolean.getBoolean("castlelib.brain.timing");

    private BrainIndex() {
    }

    static void init() {
        // The one join listener (point 6), at HIGHEST: it runs before a mod that cancels the join, so an id can be indexed for an
        // entity that never arrives. Reads therefore drop ids whose entity is gone ({@link LevelIndex#purge}). This replaces part
        // 1a's LOWEST listener, which skipped cancelled joins.
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, BrainIndex::onJoin);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, BrainIndex::onLeave);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, BrainIndex::onEnteringSection);
        // tags (and so the predator types) change only here; the roster is worked out lazily after it
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.TagsUpdatedEvent e) -> rosterEpoch++);
    }

    // ---- lq-439 part 4b: the predator roster ----

    private static final org.slf4j.Logger ROSTER_LOG = org.slf4j.LoggerFactory.getLogger("castlelib/worldbrain");
    /** Bumped when the tags reload, the herd event instance is replaced, or the test gap seam changes. */
    static int rosterEpoch;
    private static int rosterBuilt = -1;
    private static Object rosterNamed;
    private static Set<EntityType<?>> predTypes = Set.of();
    private static Set<EntityType<?>> gapTypes = Set.of();
    private static Set<EntityType<?>> forcedGap = Set.of();
    private static long gapBoxQueries;

    /** Works the predator types out once per tag or data reload (never per sample) and logs the gap list when it is not empty. */
    private static void refreshRoster() {
        dev.movingcastle.castlelib.world.brain.event.EventTables.Named named =
                dev.movingcastle.castlelib.world.brain.event.EventTables.firstEnabled(dev.movingcastle.castlelib.world.brain.event.HerdFlightKind.ID);
        if (named != rosterNamed) {
            rosterNamed = named;
            rosterEpoch++;
        }
        if (rosterBuilt == rosterEpoch) {
            return;
        }
        rosterBuilt = rosterEpoch;
        Set<EntityType<?>> preds = new HashSet<>();
        TagKey<EntityType<?>> tag = named == null ? null : named.entry().roleTag("threat");
        if (tag != null) {
            BuiltInRegistries.ENTITY_TYPE.getTag(tag).ifPresent(set -> set.forEach(h -> preds.add(h.value())));
        }
        Set<EntityType<?>> gap = new HashSet<>(forcedGap);
        for (EntityType<?> t : preds) {
            if (WorldBrainTables.modeOf(t) == BrainMode.NONE) {
                gap.add(t);
            }
        }
        predTypes = preds;
        gapTypes = gap;
        if (!gap.isEmpty()) {
            List<String> names = new ArrayList<>();
            for (EntityType<?> t : gap) {
                names.add(String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(t)));
            }
            java.util.Collections.sort(names);
            ROSTER_LOG.info("world brain: predators not indexed: {}, the box query stays for them", names);
        }
    }

    /** Brings the roster and this level's predator index up to date; the sampler calls it once per sample, a join once per join. */
    public static void syncRoster(ServerLevel level) {
        refreshRoster();
        LevelIndex index = INDEXES.get(level);
        if (index != null && index.predEpoch != rosterEpoch) {
            index.rebuildPred(level);
        }
    }

    static Set<EntityType<?>> predatorTypes() {
        refreshRoster();
        return predTypes;
    }

    /** Predator types the index never tracks (no mode), plus any the test seam forces; empty with the shipped data. */
    public static Set<EntityType<?>> gapTypes() {
        refreshRoster();
        return gapTypes;
    }

    /** The indexed predator ids in a chunk, or null; read only, and not to be changed while iterated by a caller that drops stale ids. */
    public static IntOpenHashSet predatorsIn(ServerLevel level, long chunk) {
        LevelIndex index = INDEXES.get(level);
        return index == null ? null : index.predChunks.get(chunk);
    }

    public static void noteGapBoxQuery() {
        gapBoxQueries++;
    }

    public static long gapBoxQueries() {
        return gapBoxQueries;
    }

    /** Test seam: forces these types into the gap list ({@code null} or empty clears it). */
    static void forceGapForTest(Set<EntityType<?>> types) {
        forcedGap = types == null ? Set.of() : Set.copyOf(types);
        rosterEpoch++;
    }

    /** Marks an animal the brain is about to add itself (call before {@code addFreshEntity}); consumed by the join listener. */
    public static void markBrainAdded(UUID uuid) {
        BRAIN_ADDED.add(uuid);
    }

    public static boolean isMarkedBrainAdded(UUID uuid) {
        return BRAIN_ADDED.contains(uuid);
    }

    /**
     * The hook for an animal loading from disk (empty in phase 1). A later phase matches it to its herd by the member stamp
     * ({@link BrainStamp}) here.
     */
    private static void onLoadedFromDisk(ServerLevel level, Entity entity) {
    }

    private static void onJoin(EntityJoinLevelEvent event) {
        Entity entity = event.getEntity();
        if (!BRAIN_ADDED.isEmpty() && BRAIN_ADDED.remove(entity.getUUID())) {
            // the brain made this one: it is not a new wild animal and is not indexed as one
            markedJoins++;
            return;
        }
        if (!WorldBrain.switchOn() || !(event.getLevel() instanceof ServerLevel level) || !WorldBrain.active(level)) {
            return;
        }
        if (event.loadedFromDisk()) {
            loadedFromDiskJoins++;
            onLoadedFromDisk(level, entity);
        }
        BrainMode mode = WorldBrainTables.modeOf(entity.getType());
        if (mode == BrainMode.NONE) {
            return;
        }
        LevelIndex joined = INDEXES.computeIfAbsent(level, l -> new LevelIndex());
        syncRoster(level);
        joined.add(entity.getId(), entity.chunkPosition().toLong(), mode, predTypes.contains(entity.getType()));
        joined.typeOf.put(entity.getId(), entity.getType());
        if (mode == BrainMode.DIRECTED) {
            dev.movingcastle.castlelib.world.brain.event.HerdSampler.ensure();
        }
    }

    private static void onLeave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        LevelIndex index = INDEXES.get(level);
        if (index == null) {
            return;
        }
        Entity.RemovalReason reason = event.getEntity().getRemovalReason();
        if (reason == null) {
            // Not removed: the host ended tracking because the entity moved into a section nobody can access (an unloaded chunk). It
            // stays in the world, and no join event comes when it is tracked again, so it stays indexed and keeps following its
            // section crossings. (Dropping it here lost the animal, and its predator mark, for good: g4f.)
            return;
        }
        if (reason == Entity.RemovalReason.UNLOADED_TO_CHUNK) {
            // The animal is only leaving with its chunk (the entity-unload path of far fauna, point 7). Today it is dropped as for
            // any leave; a later phase may turn it into a herd-only entry here (see the herd index and ChunkEvents).
            index.remove(event.getEntity().getId());
        } else {
            index.remove(event.getEntity().getId());
        }
    }

    private static void onEnteringSection(EntityEvent.EnteringSection event) {
        if (!event.didChunkChange() || !WorldBrain.switchOn()) {
            return;
        }
        Entity entity = event.getEntity();
        if (!(entity.level() instanceof ServerLevel level)) {
            return;
        }
        LevelIndex index = INDEXES.get(level);
        if (index == null || !index.where.containsKey(entity.getId())) {
            return;
        }
        long t0 = timing ? System.nanoTime() : 0L;
        index.move(entity.getId(), ChunkPos.asLong(event.getNewPos().x(), event.getNewPos().z()));
        crossings++;
        if (timing) {
            crossingNanos += System.nanoTime() - t0;
            timedCrossings++;
        }
    }

    static void drop(ServerLevel level) {
        INDEXES.remove(level);
    }

    /** Server stopped: nothing carries into the next world of this JVM (step triage, item 3). */
    static void clearAll() {
        INDEXES.clear();
        BRAIN_ADDED.clear();
    }

    // ---- reads (commands, tests) ----

    static LevelIndex of(ServerLevel level) {
        return INDEXES.get(level);
    }

    /** Entity ids indexed in the chunk, sorted; empty when none. */
    public static int[] idsIn(ServerLevel level, long chunk) {
        LevelIndex index = INDEXES.get(level);
        if (index != null) {
            index.purge(level, chunk);
        }
        IntOpenHashSet set = index == null ? null : index.chunks.get(chunk);
        if (set == null) {
            return new int[0];
        }
        int[] out = set.toIntArray();
        java.util.Arrays.sort(out);
        return out;
    }

    /** Calls {@code out} with each id indexed in the chunk (no copy, no sort). The set must not change during the call. */
    public static void forEachIn(ServerLevel level, long chunk, java.util.function.IntConsumer out) {
        LevelIndex index = INDEXES.get(level);
        if (index != null) {
            index.purge(level, chunk);
        }
        IntOpenHashSet set = index == null ? null : index.chunks.get(chunk);
        if (set != null) {
            set.forEach(out);
        }
    }

    private static final int[] NO_IDS = new int[0];

    /**
     * lq-311 p2a3: a copy of the ids indexed in the chunk, in set order, with no purge, no entity lookup and no boxing. A reader that
     * looks the entity up anyway calls {@link #dropStale} for an id whose entity is gone, so the index stays clean as before.
     */
    public static int[] snapshotIn(ServerLevel level, long chunk) {
        LevelIndex index = INDEXES.get(level);
        IntOpenHashSet set = index == null ? null : index.chunks.get(chunk);
        return set == null ? NO_IDS : set.toIntArray();
    }

    /** Drops an id found stale by a reader (its entity is gone or removed): out of the index, counted as a stale drop. */
    public static void dropStale(ServerLevel level, int id) {
        LevelIndex index = INDEXES.get(level);
        if (index != null && index.where.containsKey(id)) {
            index.remove(id);
            staleDropped++;
        }
    }

    /** As {@link #dropStale(ServerLevel, int)}, for a reader that found the id in this chunk's list: it leaves that list even when {@code where} disagrees. */
    public static void dropStale(ServerLevel level, long chunk, int id) {
        LevelIndex index = INDEXES.get(level);
        if (index != null) {
            index.removeFrom(chunk, id);
            staleDropped++;
        }
    }

    /** Whether any entity is indexed in the chunk. */
    public static boolean anyIn(ServerLevel level, long chunk) {
        LevelIndex index = INDEXES.get(level);
        return index != null && index.chunks.containsKey(chunk);
    }

    /** The mode an indexed entity was indexed with; {@code none} when it is not indexed. */
    public static BrainMode modeOf(ServerLevel level, int entityId) {
        LevelIndex index = INDEXES.get(level);
        if (index == null || !index.modeOf.containsKey(entityId)) {
            return BrainMode.NONE;
        }
        return BrainMode.values()[index.modeOf.get(entityId)];
    }

    public static int count(ServerLevel level) {
        LevelIndex index = INDEXES.get(level);
        return index == null ? 0 : index.size();
    }

    public static int count(ServerLevel level, BrainMode mode) {
        LevelIndex index = INDEXES.get(level);
        return index == null ? 0 : index.byMode[mode.ordinal()];
    }

    public static boolean contains(ServerLevel level, int entityId) {
        LevelIndex index = INDEXES.get(level);
        return index != null && index.where.containsKey(entityId);
    }

    // ---- herd-only entries (declared; nothing in phase 1 adds one) ----

    public static void addHerd(ServerLevel level, HerdEntry entry) {
        INDEXES.computeIfAbsent(level, l -> new LevelIndex()).addHerd(entry);
    }

    public static void removeHerd(ServerLevel level, long groupId) {
        LevelIndex index = INDEXES.get(level);
        if (index != null) {
            index.removeHerd(groupId);
        }
    }

    /** Group ids that have a herd-only entry in the chunk, sorted; empty in phase 1. */
    public static long[] herdsIn(ServerLevel level, long chunk) {
        LevelIndex index = INDEXES.get(level);
        LongOpenHashSet set = index == null ? null : index.herdsByChunk.get(chunk);
        if (set == null) {
            return new long[0];
        }
        long[] out = set.toLongArray();
        java.util.Arrays.sort(out);
        return out;
    }

    public static int herdEntryCount(ServerLevel level) {
        LevelIndex index = INDEXES.get(level);
        return index == null ? 0 : index.herdEntries.size();
    }

    /** Test seam: indexes an id with no entity behind it, as a cancelled join would leave it. */
    static void injectForTest(ServerLevel level, int id, long chunk, BrainMode mode) {
        INDEXES.computeIfAbsent(level, l -> new LevelIndex()).add(id, chunk, mode, false);
    }

    // ---- g4g: the ghost sweep ----
    // A chunk unload ends tracking with no removal reason (kept by onLeave, g4f), and the later unload-removal posts nothing, so an
    // animal of an unloaded chunk would stay indexed for good. The sweep drops an id whose entity is gone and whose chunk's
    // entities are no longer loaded; a merely hidden chunk keeps its entries.

    /** Ids checked per sweep run. */
    static final int SWEEP_PER_RUN = 32;
    private static long sweepDrops;

    static long sweepDrops() {
        return sweepDrops;
    }

    /** Called on the brain's near-pulse wake: queues one bounded sweep run for a level that has an index with entries. */
    public static void sweepWake(ServerLevel level) {
        LevelIndex index = INDEXES.get(level);
        // no player in the level: no chunk is loading or unloading because of one, and idle content costs nothing
        if (index == null || index.sweepQueued || index.where.isEmpty() || level.players().isEmpty()) {
            return;
        }
        index.sweepQueued = true;
        BrainClock.submit(WorkClass.NEAR_PULSE, () -> {
            index.sweepQueued = false;
            sweepRun(level, index, SWEEP_PER_RUN);
            return true;
        });
    }

    /** One full pass at once (tests). */
    static void sweepNow(ServerLevel level) {
        LevelIndex index = INDEXES.get(level);
        if (index == null) {
            return;
        }
        index.sweepIds.clear();
        index.sweepNext = 0;
        sweepRun(level, index, Integer.MAX_VALUE);
    }

    private static void sweepRun(ServerLevel level, LevelIndex index, int budget) {
        long t0 = System.nanoTime();
        if (index.sweepNext >= index.sweepIds.size()) {
            index.sweepIds.clear();
            index.sweepIds.addAll(index.where.keySet());
            index.sweepNext = 0;
        }
        int checked = 0;
        while (checked < budget && index.sweepNext < index.sweepIds.size()) {
            int id = index.sweepIds.getInt(index.sweepNext++);
            checked++;
            if (!index.where.containsKey(id)) {
                continue;
            }
            Entity e = level.getEntity(id);
            if ((e == null || e.isRemoved()) && !level.areEntitiesLoaded(index.where.get(id))) {
                index.remove(id);
                sweepDrops++;
            }
        }
        BrainClock.recordStage(BrainClock.Stage.INDEX_SWEEP, System.nanoTime() - t0);
    }

    static void removeForTest(ServerLevel level, int id) {
        LevelIndex index = INDEXES.get(level);
        if (index != null) {
            index.remove(id);
        }
    }

    static void plantGhostForTest(ServerLevel level, long chunk, int id) {
        INDEXES.computeIfAbsent(level, l -> new LevelIndex()).setFor(chunk).add(id);
    }

    /** Adds of an id that was already indexed (lq-311 p2a5; counted before the fix and after it). */
    public static long doubleAdds() {
        return doubleAdds;
    }

    /**
     * The index invariant of a level (lq-311 p2a5, reads only): {@code [sum of chunk-set sizes, where.size(), ghosts, largest set,
     * live entities in the largest set, byMode sum, sets]}. A ghost is an id in a set whose {@code where} chunk differs or is absent.
     */
    static long[] audit(ServerLevel level) {
        LevelIndex index = INDEXES.get(level);
        if (index == null) {
            return new long[7];
        }
        long total = 0;
        long ghosts = 0;
        int largest = 0;
        long largestLive = 0;
        for (var en : index.chunks.long2ObjectEntrySet()) {
            long chunk = en.getLongKey();
            IntOpenHashSet set = en.getValue();
            total += set.size();
            int live = 0;
            for (it.unimi.dsi.fastutil.ints.IntIterator it = set.iterator(); it.hasNext();) {
                int id = it.nextInt();
                if (!index.where.containsKey(id) || index.where.get(id) != chunk) {
                    ghosts++;
                }
                Entity e = level.getEntity(id);
                if (e != null && !e.isRemoved()) {
                    live++;
                }
            }
            if (set.size() > largest) {
                largest = set.size();
                largestLive = live;
            }
        }
        long modes = 0;
        for (int c : index.byMode) {
            modes += c;
        }
        return new long[] {total, index.where.size(), ghosts, largest, largestLive, modes, index.chunks.size()};
    }

    public static long markedJoins() {
        return markedJoins;
    }

    public static long loadedFromDiskJoins() {
        return loadedFromDiskJoins;
    }

    public static long staleDropped() {
        return staleDropped;
    }

    public static long crossings() {
        return crossings;
    }

    /** Mean nanoseconds per timed crossing, or -1 when none were timed. */
    public static long meanCrossingNanos() {
        return timedCrossings == 0 ? -1 : crossingNanos / timedCrossings;
    }

    /** Mean nanoseconds of chunk-set creation or removal per timed crossing (all crossings in the divisor), or -1. */
    public static long meanLifecycleNanosPerCrossing() {
        return timedCrossings == 0 ? -1 : lifecycleNanos / timedCrossings;
    }

    /** Chunk-set creations and removals counted in timed crossings (some crossings make none, some two). */
    public static long lifecycleOps() {
        return lifecycleOps;
    }

    static void setTiming(boolean on) {
        timing = on;
        if (on) {
            crossingNanos = 0;
            timedCrossings = 0;
            lifecycleNanos = 0;
            lifecycleOps = 0;
        }
    }

    static boolean timing() {
        return timing;
    }
}
