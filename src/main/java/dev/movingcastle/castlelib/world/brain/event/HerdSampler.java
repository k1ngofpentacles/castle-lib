package dev.movingcastle.castlelib.world.brain.event;

import dev.movingcastle.castlelib.world.brain.BrainClock;
import dev.movingcastle.castlelib.world.brain.BrainIndex;
import dev.movingcastle.castlelib.world.brain.BrainMode;
import dev.movingcastle.castlelib.world.brain.BrainOrders;
import dev.movingcastle.castlelib.world.brain.ModeEntry;
import dev.movingcastle.castlelib.world.brain.WorkClass;
import dev.movingcastle.castlelib.world.brain.WorldBrain;
import dev.movingcastle.castlelib.world.brain.WorldBrainTables;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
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
    /** PROVISIONAL(wb-9b): members sampled per wake (round-robin via the cursor), so a big herd near a player costs a few
     *  box queries per wake, not one per animal (design: "a few indexed members per tick"; executive review fix). */
    static final int SAMPLES_PER_WAKE = 8;

    private static HerdSampler instance;
    private static boolean gatherPending;
    private static int cursor;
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
        leave();
    }

    private static void wake(MinecraftServer server) {
        wakes++;
        boolean anyDirected = false;
        for (ServerLevel level : server.getAllLevels()) {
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
        private IntArrayList candidates;
        private int next;
        private int start;

        Gather(ServerLevel level) {
            this.level = level;
        }

        @Override
        public boolean run() {
            try {
                if (candidates == null) {
                    boolean timed = BrainClock.stageTiming();
                    long w0 = timed ? System.nanoTime() : 0L;
                    long k0 = timed ? BrainClock.stageClock() : 0L;
                    candidates = collect(level);
                    if (timed) {
                        BrainClock.recordStage(BrainClock.Stage.SAMPLE_COLLECT, System.nanoTime() - w0, k0);
                    }
                    gathers++;
                    start = candidates.isEmpty() ? 0 : Math.floorMod(cursor, candidates.size());
                    if (candidates.isEmpty()) {
                        gatherPending = false;
                        return true;
                    }
                    return false;
                }
                int id = candidates.getInt((start + next) % candidates.size());
                next++;
                cursor++;
                sampled++;
                boolean timed = BrainClock.stageTiming();
                long w1 = timed ? System.nanoTime() : 0L;
                long k1 = timed ? BrainClock.stageClock() : 0L;
                sample(level, id);
                if (timed) {
                    BrainClock.recordStage(BrainClock.Stage.SAMPLE, System.nanoTime() - w1, k1);
                }
                if (next >= candidates.size() || next >= SAMPLES_PER_WAKE) {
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

    private static IntArrayList collect(ServerLevel level) {
        IntOpenHashSet seen = new IntOpenHashSet();
        IntArrayList out = new IntArrayList();
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator()) {
                continue;
            }
            int px = p.chunkPosition().x;
            int pz = p.chunkPosition().z;
            for (int dx = -NEAR_CHUNKS; dx <= NEAR_CHUNKS; dx++) {
                for (int dz = -NEAR_CHUNKS; dz <= NEAR_CHUNKS; dz++) {
                    BrainIndex.forEachIn(level, ChunkPos.asLong(px + dx, pz + dz), id -> {
                        if (out.size() < MAX_CANDIDATES && BrainIndex.modeOf(level, id) == BrainMode.DIRECTED && seen.add(id)) {
                            out.add(id);
                        }
                    });
                }
            }
        }
        out.sort(null);
        return out;
    }

    /** One member: skipped unless it is an unkept directed animal in an entity-ticking chunk that is not cooling down. */
    /** Test seam (lq-439): samples one chosen member now, so a test can force the round-robin order. */
    public static void sampleOne(ServerLevel level, int id) {
        sample(level, id);
    }

    private static void sample(ServerLevel level, int id) {
        if (!WorldBrain.active(level) || !(level.getEntity(id) instanceof Mob m) || !m.isAlive() || !BrainOrders.accepts(m)) {
            return;
        }
        long now = level.getGameTime();
        if (HerdFlightKind.onCooldown(id, now) || !level.isPositionEntityTicking(m.blockPosition())) {
            return;
        }
        EventTables.Named named = EventTables.firstEnabled(HerdFlightKind.ID);
        if (named == null) {
            return;
        }
        EventEntry entry = named.entry();
        TagKey<EntityType<?>> threat = entry.roleTag("threat");
        if (threat != null && m.getType().is(threat)) {
            return; // a predator does not flee predators
        }
        double walk = walkRange(entry, m.getType());
        double sprint = walk * entry.num("sprint_factor", SPRINT_FACTOR);
        double sneak = walk * entry.num("sneak_factor", SNEAK_FACTOR);
        Vec3 cause = null;
        double best = Double.MAX_VALUE;
        // players come from the level's player list (a short list), not from the box query
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || !p.isAlive()) {
                continue;
            }
            double r = p.isShiftKeyDown() ? sneak : p.isSprinting() ? sprint : walk;
            double d2 = p.distanceToSqr(m);
            if (r > 0.0 && d2 <= r * r && d2 < best) {
                best = d2;
                cause = p.position();
            }
        }
        // the one entity box query for this member: a mob of the predators tag
        if (threat != null && sprint > 0.0) {
            long b0 = BrainClock.stageTiming() ? BrainClock.stageClock() : 0L;
            AABB box = m.getBoundingBox().inflate(sprint);
            List<Entity> found = level.getEntities(m, box, e -> e.isAlive() && e.getType().is(threat));
            for (Entity e : found) {
                double d2 = e.distanceToSqr(m);
                if (d2 <= sprint * sprint && d2 < best) {
                    best = d2;
                    cause = e.position();
                }
            }
            if (b0 != 0L) {
                BrainClock.recordSub(BrainClock.Stage.SAMPLE_BOX, b0);
            }
        }
        if (cause != null) {
            causesFound++;
            if (EventRunner.trigger(level, HerdFlightKind.ID, new EventCause(cause, id, "a herd animal was alarmed", EventCause.Kind.SIGHT)) == null) {
                triggersAccepted++;
            }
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
        return WorldBrainTables.entryFor(type).flatMap(ModeEntry::alarmWalkRange).orElseGet(() -> entry.num("walk_range", DEFAULT_WALK_RANGE));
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
