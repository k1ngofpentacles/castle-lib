package dev.movingcastle.castlelib.world.brain.event;

import dev.movingcastle.castlelib.world.brain.BrainClock;
import dev.movingcastle.castlelib.world.brain.BrainIndex;
import dev.movingcastle.castlelib.world.brain.BrainMode;
import dev.movingcastle.castlelib.world.brain.BrainOrders;
import dev.movingcastle.castlelib.world.brain.ModeEntry;
import dev.movingcastle.castlelib.world.brain.Order;
import dev.movingcastle.castlelib.world.brain.WorkClass;
import dev.movingcastle.castlelib.world.brain.WorldBrain;
import dev.movingcastle.castlelib.world.brain.WorldBrainTables;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import java.util.Optional;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The causes of event 1. Cause A: a directed, unkept herd animal is hurt ({@code LivingDamageEvent.Post}, server side, an
 * indexed id, so nothing at all when the brain is inactive on the level). Cause B, the everyday sampler: every
 * {@link #WAKE_INTERVAL} ticks a cheap check asks whether any player has indexed animals within {@link #NEAR_CHUNKS} chunks
 * (64 blocks); only then does it queue one gather item on the everyday allowance, which lists the directed members in range and
 * then samples them one per work item, round-robin across wakes. Idle with no player near: nothing is queued. The wake listener
 * is on the bus only once a directed animal has joined an active level, and leaves it when none is left.
 */
public final class HerdSampler {
    /** PROVISIONAL(wb-9): a wake check every this many ticks (the sampling cadence; the ranges are in the instance data). */
    static final int WAKE_INTERVAL = 10;
    /** 64 blocks: the sampler looks at animals in chunks this close to a player (a square of chunks). */
    static final int NEAR_CHUNKS = 4;
    static final int MAX_CANDIDATES = 256;
    /** PROVISIONAL(wb-9b): samples per wake (one per chunk, nearest chunks first, lap by lap since h1), so a big herd near a player costs
     *  a few box queries per wake, not one per animal (design: "a few indexed members per tick"; executive review fix). */
    static final int SAMPLES_PER_WAKE = 8;

    private static HerdSampler instance;
    private static boolean gatherPending;
    private static long wakes;
    private static long gathers;
    private static long sampled;

    private HerdSampler() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, HerdSampler::onDamage);
    }

    /** Puts the wake listener on the bus (called when a directed animal is indexed). */
    public static void ensure() {
        if (instance == null) {
            instance = new HerdSampler();
            NeoForge.EVENT_BUS.register(instance);
        }
    }

    private static void leave() {
        if (instance != null) {
            NeoForge.EVENT_BUS.unregister(instance);
            instance = null;
        }
        KEPT.clear();
        LAPS.clear();
        gatherPending = false;
    }

    /** Clears the pending-gather flag (a gather dropped with the clock never resets it; test seam and leave). */
    public static void resetGatherPending() {
        gatherPending = false;
    }

    // ---- cause A ----

    private static void onDamage(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level) || !WorldBrain.switchOn()) {
            return;
        }
        if (BrainIndex.modeOf(level, mob.getId()) != BrainMode.DIRECTED || !BrainOrders.accepts(mob)) {
            return;
        }
        DamageSource source = event.getSource();
        Vec3 from = source.getEntity() != null ? source.getEntity().position()
                : source.getSourcePosition() != null ? source.getSourcePosition() : mob.position();
        EventRunner.trigger(level, HerdFlightKind.ID, new EventCause(from, mob.getId(), "a herd animal was hurt", EventCause.Kind.HURT));
    }

    // ---- cause B ----

    @SubscribeEvent
    public void onTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % WAKE_INTERVAL != 0) {
            return;
        }
        wake(event.getServer());
    }

    @SubscribeEvent
    public void onStopped(ServerStoppedEvent event) {
        gatherPending = false;
        dropKept();
        leave();
    }

    private static void wake(MinecraftServer server) {
        wakes++;
        boolean anyDirected = false;
        for (ServerLevel level : server.getAllLevels()) {
            BrainIndex.sweepWake(level);
            if (BrainIndex.count(level, BrainMode.DIRECTED) == 0) {
                continue;
            }
            anyDirected = true;
            if (!gatherPending && WorldBrain.active(level) && playerNearAnimals(level)) {
                gatherPending = true;
                BrainClock.submit(WorkClass.NEAR_PULSE, new Gather(level));
            }
        }
        if (!anyDirected) {
            leave();
        }
    }

    /** True when some player has an indexed animal in a chunk within {@link #NEAR_CHUNKS}: a few dozen hash lookups, no entity access. */
    static boolean playerNearAnimals(ServerLevel level) {
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator()) {
                continue;
            }
            int px = p.chunkPosition().x;
            int pz = p.chunkPosition().z;
            for (int dx = -NEAR_CHUNKS; dx <= NEAR_CHUNKS; dx++) {
                for (int dz = -NEAR_CHUNKS; dz <= NEAR_CHUNKS; dz++) {
                    if (BrainIndex.anyIn(level, ChunkPos.asLong(px + dx, pz + dz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** One pass: first run lists the candidates, each later run samples one of them. */
    private static final class Gather implements BrainClock.WorkItem {
        private final ServerLevel level;
        /** h1: the chunks (longs) that hold a directed animal, nearest a player first. */
        private LongArrayList candidates;
        /** The next entry of {@link #candidates} to look at, and the samples this gather has taken. */
        private int scan;
        private int samples;
        /** Watchers whose recheck is due, taken off the list when the gather lists its candidates; sampled before the round-robin. */
        private final int[] rechecks = new int[HerdFlightKind.WATCH_LIST_MAX];
        private int recheckCount;
        private int recheckNext;

        Gather(ServerLevel level) {
            this.level = level;
        }

        // lq-439 part 4c: the collect state (phase 0 not begun, 1 reading slices, 2 sort and finish)
        private int phase;
        private LongOpenHashSet seen;
        private LongArrayList building;
        private int[] pcx;
        private int[] pcz;
        private int players;
        private int slot;
        private int slots;

        /** One collect run: true when {@link #candidates} is set (kept list reused, or the sort run done). */
        private boolean collectRun() {
            if (phase == 0) {
                Kept kept = KEPT.get(level);
                if (kept != null && wakes - kept.wake() < KEEP_WAKES) {
                    candidates = kept.list();
                    phase = 3;
                    return true;
                }
                collects++;
                int n = 0;
                int[] xs = new int[level.players().size()];
                int[] zs = new int[xs.length];
                for (int i = 0; i < xs.length; i++) {
                    ServerPlayer p = level.players().get(i);
                    if (p.isSpectator()) {
                        continue;
                    }
                    xs[n] = p.chunkPosition().x;
                    zs[n] = p.chunkPosition().z;
                    n++;
                }
                pcx = xs;
                pcz = zs;
                players = n;
                slots = n * NEAR_ORDER_X.length;
                seen = new LongOpenHashSet();
                building = new LongArrayList();
                phase = 1;
            }
            if (phase == 1) {
                // h1: the slots go ring by ring (nearest offsets first), every player in turn, so the cap of 256 chunks drops the farthest
                for (int n = 0; n < COLLECT_CHUNKS_PER_RUN && slot < slots; n++, slot++) {
                    int pi = slot % players;
                    int ring = slot / players;
                    long chunk = ChunkPos.asLong(pcx[pi] + NEAR_ORDER_X[ring], pcz[pi] + NEAR_ORDER_Z[ring]);
                    if (building.size() < MAX_CANDIDATES && seen.add(chunk) && hasDirected(level, chunk)) {
                        building.add(chunk);
                    }
                }
                if (slot >= slots) {
                    phase = 2;
                }
                return false;
            }
            candidates = building;
            if (!building.isEmpty() && level.getServer().getLevel(level.dimension()) == level) {
                KEPT.put(level, new Kept(building, wakes));
            }
            phase = 3;
            return true;
        }

        /** One sample with the SAMPLE stage record (part 2). */
        private void sampleTimed(int id) {
            boolean timed = BrainClock.stageTiming();
            long w1 = timed ? System.nanoTime() : 0L;
            long k1 = timed ? BrainClock.stageClock() : 0L;
            sample(level, id);
            if (timed) {
                BrainClock.recordStage(BrainClock.Stage.SAMPLE, System.nanoTime() - w1, k1);
            }
        }

        @Override
        public boolean run() {
            try {
                if (candidates == null) {
                    boolean timed = BrainClock.stageTiming();
                    long w0 = timed ? System.nanoTime() : 0L;
                    long k0 = timed ? BrainClock.stageClock() : 0L;
                    boolean done = collectRun();
                    if (timed) {
                        BrainClock.recordStage(BrainClock.Stage.SAMPLE_COLLECT, System.nanoTime() - w0, k0);
                    }
                    if (!done) {
                        return false;
                    }
                    gathers++;
                    raysLeft = RAYS_PER_GATHER;
                    if (candidates.isEmpty()) {
                        gatherPending = false;
                        return true;
                    }
                    EventTables.Named named = EventTables.firstEnabled(HerdFlightKind.ID);
                    int per = named == null ? HerdFlightKind.DEFAULT_WATCH_RECHECK_PER_GATHER
                            : (int) named.entry().num("watch_recheck_per_gather", HerdFlightKind.DEFAULT_WATCH_RECHECK_PER_GATHER);
                    recheckCount = per <= 0 ? 0 : HerdFlightKind.takeDueWatchers(level, level.getGameTime(), per, rechecks);
                    return false;
                }
                if (recheckNext < recheckCount) {
                    // a due watcher is looked at again before the round-robin (sample drops one that is gone or fleeing)
                    sampleTimed(rechecks[recheckNext++]);
                    return false;
                }
                // h1: the next chunk of this lap that holds a directed animal; the animal nearest a player is the sample. A chunk already
                // sampled this lap, an empty one and a gone one cost no sample.
                LongOpenHashSet lap = lapOf(level);
                int looked = 0;
                while (scan < candidates.size() && looked < SCAN_PER_RUN) {
                    long chunk = candidates.getLong(scan++);
                    looked++;
                    if (!lap.add(chunk)) {
                        continue;
                    }
                    int id = nearestDirected(level, chunk);
                    if (id < 0) {
                        continue;
                    }
                    samples++;
                    sampled++;
                    if (trackSamples) {
                        SAMPLE_COUNTS.addTo(id, 1);
                    }
                    sampleTimed(id);
                    break;
                }
                boolean end = scan >= candidates.size();
                if (end) {
                    // every chunk of the list is in the lap set now: the lap is whole, the next one starts from the nearest
                    lap.clear();
                }
                if (end || samples >= SAMPLES_PER_WAKE) {
                    gatherPending = false;
                    return true;
                }
                return false;
            } catch (RuntimeException e) {
                gatherPending = false;
                throw e;
            }
        }
    }

    /** lq-439 part 4c: chunks one collect slice reads (a player's 9 x 9 square is 3 slices). */
    static final int COLLECT_CHUNKS_PER_RUN = 27;
    /** PROVISIONAL(wb-9c): wakes (40 ticks) a finished candidate list is kept per level before a fresh collect; a cost figure, no behaviour source. */
    static final int KEEP_WAKES = 4;

    private record Kept(LongArrayList list, long wake) {
    }

    private static final java.util.Map<ServerLevel, Kept> KEPT = new java.util.HashMap<>();
    /** h1: per level, the chunks sampled in the current lap; survives a fresh collect, so far chunks are reached even when the list is rebuilt. */
    private static final java.util.Map<ServerLevel, LongOpenHashSet> LAPS = new java.util.HashMap<>();
    /** List entries one run looks at when it finds nothing to sample (skipped chunks cost a hash lookup each). */
    static final int SCAN_PER_RUN = 32;
    /** The 9 x 9 offsets of a player's chunk square, sorted by dx squared plus dz squared (ties by dx, then dz); built once. */
    private static final int[] NEAR_ORDER_X;
    private static final int[] NEAR_ORDER_Z;

    static {
        int side = NEAR_CHUNKS * 2 + 1;
        long[] keyed = new long[side * side];
        for (int i = 0; i < keyed.length; i++) {
            int dx = i / side - NEAR_CHUNKS;
            int dz = i % side - NEAR_CHUNKS;
            keyed[i] = ((long) (dx * dx + dz * dz) << 16) | ((long) (dx + NEAR_CHUNKS) << 8) | (dz + NEAR_CHUNKS);
        }
        java.util.Arrays.sort(keyed);
        NEAR_ORDER_X = new int[keyed.length];
        NEAR_ORDER_Z = new int[keyed.length];
        for (int i = 0; i < keyed.length; i++) {
            NEAR_ORDER_X[i] = (int) ((keyed[i] >> 8) & 0xFF) - NEAR_CHUNKS;
            NEAR_ORDER_Z[i] = (int) (keyed[i] & 0xFF) - NEAR_CHUNKS;
        }
    }

    private static LongOpenHashSet lapOf(ServerLevel level) {
        LongOpenHashSet lap = LAPS.get(level);
        if (lap == null) {
            lap = new LongOpenHashSet();
            LAPS.put(level, lap);
        }
        return lap;
    }

    /** Whether the chunk holds an indexed directed animal. */
    private static boolean hasDirected(ServerLevel level, long chunk) {
        int[] ids = BrainIndex.snapshotIn(level, chunk);
        for (int i = 0; i < ids.length; i++) {
            if (BrainIndex.modeOf(level, ids[i]) == BrainMode.DIRECTED) {
                return true;
            }
        }
        return false;
    }

    /** The directed animal of the chunk nearest any non-spectator player now (fresh positions, no world query); -1 when none is left. */
    private static int nearestDirected(ServerLevel level, long chunk) {
        int[] ids = BrainIndex.snapshotIn(level, chunk);
        List<ServerPlayer> players = level.players();
        int best = -1;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < ids.length; i++) {
            int id = ids[i];
            if (BrainIndex.modeOf(level, id) != BrainMode.DIRECTED) {
                continue;
            }
            Entity e = level.getEntity(id);
            if (e == null || e.isRemoved()) {
                continue;
            }
            double d = Double.MAX_VALUE;
            for (int k = 0; k < players.size(); k++) {
                ServerPlayer p = players.get(k);
                if (!p.isSpectator()) {
                    d = Math.min(d, p.distanceToSqr(e));
                }
            }
            if (best < 0 || d < bestD) {
                best = id;
                bestD = d;
            }
        }
        return best;
    }

    /** Test seam: true when the sampler walks the chunks (h1), so a test written for it skips on a jar without it. */
    public static boolean perChunk() {
        return true;
    }

    /** Test seam: chunks in the level's current candidate list (0 when none is kept). */
    public static int lapChunks(ServerLevel level) {
        Kept kept = KEPT.get(level);
        return kept == null ? 0 : kept.list().size();
    }
    private static long collects;
    private static boolean trackSamples;
    private static final it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap SAMPLE_COUNTS = new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap();

    /** Drops every kept list (level unload, server stop, the tests' resetEvents). */
    public static void dropKept() {
        KEPT.clear();
        LAPS.clear();
        SAMPLE_COUNTS.clear();
        trackSamples = false;
    }

    private static void dropKept(ServerLevel level) {
        KEPT.remove(level);
        LAPS.remove(level);
    }

    public static long collects() {
        return collects;
    }

    public static void trackSamples(boolean on) {
        trackSamples = on;
        SAMPLE_COUNTS.clear();
    }

    public static int sampledCount(int id) {
        return SAMPLE_COUNTS.get(id);
    }

    @SubscribeEvent
    public void onLevelUnload(net.neoforged.neoforge.event.level.LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            dropKept(level);
        }
    }

    /** One member: skipped unless it is an unkept directed animal in an entity-ticking chunk that is not cooling down. */
    /** Test seam (lq-439): samples one chosen member now, so a test can force the round-robin order. */
    public static void sampleOne(ServerLevel level, int id) {
        raysLeft = RAYS_PER_GATHER;
        sample(level, id);
    }

    /** The predators one sample found (server thread only; cleared before the sample ends). */
    private static final List<Entity> FOUND = new java.util.ArrayList<>();

    private static void sample(ServerLevel level, int id) {
        if (!WorldBrain.active(level) || !(level.getEntity(id) instanceof Mob m) || !m.isAlive() || !BrainOrders.accepts(m)) {
            return;
        }
        long now = level.getGameTime();
        EventTables.Named named = EventTables.firstEnabled(HerdFlightKind.ID);
        if (named == null) {
            return;
        }
        EventEntry entry = named.entry();
        if (HerdFlightKind.fleeing(entry, id, now) || !level.isPositionEntityTicking(m.blockPosition())) {
            return;
        }
        TagKey<EntityType<?>> threat = entry.roleTag("threat");
        if (threat != null && m.getType().is(threat)) {
            return; // a predator does not flee predators
        }
        double walk = walkRange(entry, m.getType());
        double sprint = walk * entry.num("sprint_factor", SPRINT_FACTOR);
        double sneak = walk * entry.num("sneak_factor", SNEAK_FACTOR);
        double alert = Math.max(1.0, entry.num("alert_factor", HerdFlightKind.DEFAULT_ALERT_FACTOR));
        Vec3 cause = null;
        Entity causeEnt = null;
        double best = Double.MAX_VALUE;
        Vec3 bandCause = null;
        Entity bandEnt = null;
        double bandBest = Double.MAX_VALUE;
        // players come from the level's player list (a short list), not from the box query
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || !p.isAlive()) {
                continue;
            }
            double r = p.isShiftKeyDown() ? sneak : p.isSprinting() ? sprint : walk;
            double d2 = p.distanceToSqr(m);
            if (r > 0.0 && d2 <= r * r) {
                if (d2 < best) {
                    best = d2;
                    cause = p.position();
                    causeEnt = p;
                }
            } else if (r > 0.0 && d2 <= r * alert * r * alert && d2 < bandBest) {
                bandBest = d2;
                bandCause = p.position();
                bandEnt = p;
            }
        }
        // lq-439 part 4b: predators come from the brain's predator index, over the chunks within the band's outer edge; a box query
        // stays only for predator types the index never tracks (none with the shipped data)
        if (threat != null && sprint > 0.0) {
            long b0 = BrainClock.stageTiming() ? BrainClock.stageClock() : 0L;
            double outer = sprint * alert;
            BrainIndex.syncRoster(level);
            List<Entity> found = FOUND;
            found.clear();
            int cx0 = Mth.floor((m.getX() - outer)) >> 4;
            int cx1 = Mth.floor((m.getX() + outer)) >> 4;
            int cz0 = Mth.floor((m.getZ() - outer)) >> 4;
            int cz1 = Mth.floor((m.getZ() + outer)) >> 4;
            IntArrayList stale = null;
            for (int cx = cx0; cx <= cx1; cx++) {
                for (int cz = cz0; cz <= cz1; cz++) {
                    IntOpenHashSet ids = BrainIndex.predatorsIn(level, ChunkPos.asLong(cx, cz));
                    if (ids == null) {
                        continue;
                    }
                    for (it.unimi.dsi.fastutil.ints.IntIterator it = ids.iterator(); it.hasNext();) {
                        int pid = it.nextInt();
                        Entity e = level.getEntity(pid);
                        if (e == null || e.isRemoved()) {
                            if (stale == null) {
                                stale = new IntArrayList();
                            }
                            stale.add(pid);
                            continue;
                        }
                        if (e != m && e.isAlive()) {
                            found.add(e);
                        }
                    }
                }
            }
            if (stale != null) {
                for (int i = 0; i < stale.size(); i++) {
                    BrainIndex.dropStale(level, stale.getInt(i));
                }
            }
            java.util.Set<EntityType<?>> gap = BrainIndex.gapTypes();
            if (!gap.isEmpty()) {
                BrainIndex.noteGapBoxQuery();
                found.addAll(level.getEntities(m, m.getBoundingBox().inflate(outer), e -> e.isAlive() && gap.contains(e.getType())));
            }
            for (Entity e : found) {
                double d2 = e.distanceToSqr(m);
                if (d2 <= sprint * sprint) {
                    if (d2 < best) {
                        best = d2;
                        cause = e.position();
                        causeEnt = e;
                    }
                } else if (d2 <= outer * outer && d2 < bandBest) {
                    bandBest = d2;
                    bandCause = e.position();
                    bandEnt = e;
                }
            }
            found.clear();
            if (b0 != 0L) {
                BrainClock.recordSub(BrainClock.Stage.SAMPLE_BOX, b0);
            }
        }
        double calm = entry.num("meter_calm_ticks", HerdFlightKind.DEFAULT_METER_CALM_TICKS);
        double fleeLine = entry.num("meter_flee", HerdFlightKind.DEFAULT_METER_FLEE);
        // lq-439 part 4a: the cause the sample would act on (inside range first, else the band's) must be in sight; one ray, nearest only
        Entity actOn = cause != null ? causeEnt : bandCause != null ? bandEnt : null;
        if (actOn != null && !inSight(m, actOn)) {
            return;
        }
        if (cause != null) {
            // inside the flight distance: flee at once, as before. The flight's start (onStart) puts the meter above the flee line;
            // it is not raised here, because the cast leaves out an animal that is already fleeing, the alarmed one included
            trigger(level, id, cause);
        } else if (bandCause != null) {
            // the watch band: one sighting is a stare, a second (or a skittish animal's first) is a flight
            double meter = HerdFlightKind.meterNow(id, now, calm) + 1.0;
            if (meter >= fleeLine) {
                trigger(level, id, bandCause);
            } else {
                HerdFlightKind.addMeter(id, now, calm, 1.0);
            }
            if (meter < fleeLine && meter >= entry.num("meter_watch", HerdFlightKind.DEFAULT_METER_WATCH)) {
                Vec3 eye = bandCause.add(0.0, BrainTells.THREAT_EYE_HEIGHT, 0.0);
                if (BrainOrders.give(m, Order.watch(eye, (int) entry.num("watch_ticks", HerdFlightKind.DEFAULT_WATCH_TICKS)))) {
                    HerdFlightKind.noteBandWatch();
                    HerdFlightKind.addWatcher(level, id, now + (long) entry.num("watch_recheck_ticks", HerdFlightKind.DEFAULT_WATCH_RECHECK_TICKS));
                }
            }
        }
    }

    /** lq-439 part 4a: rays a gather may spend (the ruling: at most 2 per gather). */
    static final int RAYS_PER_GATHER = 2;
    private static int raysLeft = RAYS_PER_GATHER;
    private static long raysSpent;
    private static long causesHidden;

    /** Vanilla's own test (Sensing.hasLineOfSight -> LivingEntity.hasLineOfSight: eye to eye, ClipContext.Block.COLLIDER). Out of budget: false, nothing acts this wake. */
    private static boolean inSight(Mob m, Entity target) {
        if (raysLeft <= 0) {
            return false;
        }
        raysLeft--;
        raysSpent++;
        long r0 = BrainClock.stageTiming() ? BrainClock.stageClock() : 0L;
        boolean seen = m.getSensing().hasLineOfSight(target);
        if (r0 != 0L) {
            BrainClock.recordSub(BrainClock.Stage.SAMPLE_RAY, r0);
        }
        if (!seen) {
            causesHidden++;
        }
        return seen;
    }

    public static long raysSpent() {
        return raysSpent;
    }

    public static long causesHidden() {
        return causesHidden;
    }

    private static void trigger(ServerLevel level, int id, Vec3 cause) {
        causesFound++;
        if (EventRunner.trigger(level, HerdFlightKind.ID, new EventCause(cause, id, "a herd animal was alarmed", EventCause.Kind.SIGHT)) == null) {
            triggersAccepted++;
        }
    }

    /** lq-439 part 2 (bench reads): samples that found a cause, and of those the triggers the runner accepted. */
    private static long causesFound;
    private static long triggersAccepted;

    public static long causesFound() {
        return causesFound;
    }

    public static long triggersAccepted() {
        return triggersAccepted;
    }

    /** PROVISIONAL(wb-9): the instance default walking range, used when the type's mode entry names none. */
    private static final double DEFAULT_WALK_RANGE = 6.0;
    /** PROVISIONAL(wb-9): sprint range = walk range x this (direction sourced, no metres). */
    private static final double SPRINT_FACTOR = 2.0;
    /** PROVISIONAL(wb-9): sneak range = walk range x this. */
    private static final double SNEAK_FACTOR = 0.0;

    /** The walking alarm range for a type: its mode entry's {@code alarm_walk_range}, else the instance's {@code walk_range}. */
    static double walkRange(EventEntry entry, EntityType<?> type) {
        Optional<ModeEntry> mode = WorldBrainTables.entryFor(type);
        if (mode.isPresent()) {
            Optional<Double> own = mode.get().alarmWalkRange();
            if (own.isPresent()) {
                return own.get();
            }
        }
        return entry.num("walk_range", DEFAULT_WALK_RANGE);
    }

    /** Read for tests: gait 0 walking, 1 sprinting, 2 sneaking; -1 when no herd event is loaded. */
    public static double alarmRange(EntityType<?> type, int gait) {
        EventTables.Named named = EventTables.firstEnabled(HerdFlightKind.ID);
        if (named == null) {
            return -1.0;
        }
        EventEntry entry = named.entry();
        double walk = walkRange(entry, type);
        return gait == 1 ? walk * entry.num("sprint_factor", SPRINT_FACTOR)
                : gait == 2 ? walk * entry.num("sneak_factor", SNEAK_FACTOR) : walk;
    }

    // ---- reads (commands, tests) ----

    public static long wakes() {
        return wakes;
    }

    public static long gathers() {
        return gathers;
    }

    public static long sampled() {
        return sampled;
    }

    public static boolean listening() {
        return instance != null;
    }
}
