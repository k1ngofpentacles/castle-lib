package dev.movingcastle.castlelib.world.brain.event;

import dev.movingcastle.castlelib.world.brain.BrainClock;
import dev.movingcastle.castlelib.world.brain.LedgerItem;
import dev.movingcastle.castlelib.world.brain.LedgerKinds;
import dev.movingcastle.castlelib.world.brain.WorkClass;
import dev.movingcastle.castlelib.world.brain.WorldBrain;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;

/**
 * The carcass ledger (design: event 2). A carcass is a ledger item of kind {@code castlelib:carcass}: position, mass, a signal
 * that decays linearly to nothing over its lifetime, the killer's type and the tick it was made. In memory only, per level, under
 * an id that is never reused in a server run. It is made by one {@link LivingDeathEvent} listener (no scan), dropped when its
 * chunk unloads, and dropped when its signal ends by a due-time item on the event upkeep class (nothing runs per tick for it).
 * A player's death never makes one (user W9).
 */
public final class Carcasses {
    /** PROVISIONAL(wb-13): a carcass is made only where the block light at the death spot is below this. */
    public static final int LIGHT_BELOW = 8;
    /** PROVISIONAL(wb-14): the signal decays over this many ticks (2 minutes). */
    public static final int SIGNAL_TICKS = 2400;
    /** PROVISIONAL(wb-14): the mass is the dead type's bounding box volume, clamped to this range. */
    public static final double MASS_MIN = 0.1;
    public static final double MASS_MAX = 4.0;
    /** PROVISIONAL(wb-14): live carcasses per level (a mass die-off makes no more than this). */
    public static final int MAX_PER_LEVEL = 128;

    /** One carcass. The signal and the gathering flag are the only things that change. */
    public static final class Carcass {
        public final long id;
        public final Vec3 pos;
        public final double mass;
        public final ResourceLocation killer;
        public final long createdTick;
        public final int signalTicks;
        /** Set when a scavenger gathering was started for it: one gathering per carcass. */
        boolean gathered;
        /** The due-time item that ends it; taken out of the queue when the carcass is dropped early. */
        BrainClock.WorkItem endItem;

        Carcass(long id, Vec3 pos, double mass, ResourceLocation killer, long createdTick, int signalTicks) {
            this.id = id;
            this.pos = pos;
            this.mass = mass;
            this.killer = killer;
            this.createdTick = createdTick;
            this.signalTicks = signalTicks;
        }

        public String key() {
            return Long.toHexString(id);
        }

        public long chunk() {
            return ChunkPos.asLong(BlockPos.containing(pos));
        }

        /** The ticks of signal left at this game time (0 or more). */
        public int remaining(long gameTime) {
            return (int) Math.max(0L, createdTick + signalTicks - gameTime);
        }

        /** The signal strength, 1 when new, 0 when spent (linear). */
        public double signal(long gameTime) {
            return signalTicks <= 0 ? 0.0 : remaining(gameTime) / (double) signalTicks;
        }

        public boolean gathered() {
            return gathered;
        }

        public LedgerItem toLedgerItem(long gameTime) {
            CompoundTag t = new CompoundTag();
            t.putDouble("x", pos.x);
            t.putDouble("y", pos.y);
            t.putDouble("z", pos.z);
            t.putDouble("mass", mass);
            t.putDouble("signal", signal(gameTime));
            t.putString("killer", killer == null ? "" : killer.toString());
            t.putLong("created", createdTick);
            return new LedgerItem(LedgerKinds.CARCASS, key(), t);
        }
    }

    private static final Map<ServerLevel, Map<Long, Carcass>> BY_LEVEL = new WeakHashMap<>();
    private static long nextId = 1L;
    private static long made;
    /** The test seam: a signal length to use instead of the instance's, or -1. */
    private static volatile int signalOverride = -1;

    private Carcasses() {
    }

    static void init() {
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, Carcasses::onDeath);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, Carcasses::onChunkUnload);
    }

    // ---- making ----

    private static void onDeath(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead instanceof Player || !(dead.level() instanceof ServerLevel level) || !WorldBrain.active(level)) {
            return;
        }
        EventTables.Named named = EventTables.firstEnabled(ScavengerGatheringKind.ID);
        if (named == null || named.entry().roleTag("source") == null || !dead.getType().is(named.entry().roleTag("source"))) {
            return;
        }
        ResourceLocation killer = event.getSource().getEntity() == null ? null
                : BuiltInRegistries.ENTITY_TYPE.getKey(event.getSource().getEntity().getType());
        BlockPos at = dead.blockPosition();
        if (level.getBrightness(LightLayer.BLOCK, at) >= (int) named.entry().num("light_below", LIGHT_BELOW)) {
            return;
        }
        Carcass c = make(level, named.entry(), dead.position(), massOf(dead.getType(), named.entry()), killer);
        if (c != null) {
            // the cast scans the index's chunk lists: do that as event work, not inside the death event
            BrainClock.submit(WorkClass.EVENT_UPKEEP, () -> {
                if (alive(level, c.id)) {
                    EventRunner.trigger(level, ScavengerGatheringKind.ID, new EventCause(c.pos, -1, "carcass " + c.key(), EventCause.Kind.CARCASS));
                }
                return true;
            });
        }
    }

    /** Mass from the type's bounding box volume (width x width x height), clamped. */
    static double massOf(EntityType<?> type, EventEntry entry) {
        double w = type.getDimensions().width();
        double v = w * w * type.getDimensions().height();
        return Math.max(entry.num("mass_min", MASS_MIN), Math.min(entry.num("mass_max", MASS_MAX), v));
    }

    /** Makes a carcass and queues its end. Null when the level already holds the maximum. */
    @Nullable
    public static Carcass make(ServerLevel level, EventEntry entry, Vec3 pos, double mass, @Nullable ResourceLocation killer) {
        Map<Long, Carcass> map = BY_LEVEL.computeIfAbsent(level, l -> new LinkedHashMap<>());
        if (map.size() >= (int) entry.num("max_carcasses", MAX_PER_LEVEL)) {
            return null;
        }
        int ticks = signalOverride >= 0 ? signalOverride : (int) entry.num("signal_ticks", SIGNAL_TICKS);
        Carcass c = new Carcass(nextId++, pos, mass, killer, level.getGameTime(), ticks);
        map.put(c.id, c);
        made++;
        long id = c.id;
        c.endItem = () -> {
            drop(level, id);
            return true;
        };
        BrainClock.submitAt(WorkClass.EVENT_UPKEEP, level.getServer().getTickCount() + Math.max(1, ticks), c.endItem);
        return c;
    }

    // ---- dropping ----

    static void drop(ServerLevel level, long id) {
        Map<Long, Carcass> map = BY_LEVEL.get(level);
        if (map != null) {
            map.remove(id);
        }
    }

    private static void onChunkUnload(ChunkEvent.Unload event) {
        if (BY_LEVEL.isEmpty() || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        dropChunk(level, event.getChunk().getPos().toLong());
    }

    /** Drops every carcass in the chunk (the chunk is unloading). */
    public static int dropChunk(ServerLevel level, long chunk) {
        Map<Long, Carcass> map = BY_LEVEL.get(level);
        if (map == null || map.isEmpty()) {
            return 0;
        }
        int before = map.size();
        map.values().removeIf(c -> {
            if (c.chunk() != chunk) {
                return false;
            }
            cancelEnd(c);
            return true;
        });
        return before - map.size();
    }

    private static void cancelEnd(Carcass c) {
        if (c.endItem != null) {
            BrainClock.cancel(WorkClass.EVENT_UPKEEP, c.endItem);
        }
    }

    public static void dropLevel(ServerLevel level) {
        Map<Long, Carcass> map = BY_LEVEL.remove(level);
        if (map != null) {
            map.values().forEach(Carcasses::cancelEnd);
        }
    }

    // ---- reads ----

    public static boolean alive(ServerLevel level, long id) {
        Map<Long, Carcass> map = BY_LEVEL.get(level);
        return map != null && map.containsKey(id);
    }

    public static int count(ServerLevel level) {
        Map<Long, Carcass> map = BY_LEVEL.get(level);
        return map == null ? 0 : map.size();
    }

    public static List<Carcass> inChunk(ServerLevel level, long chunk) {
        List<Carcass> out = new ArrayList<>();
        Map<Long, Carcass> map = BY_LEVEL.get(level);
        if (map != null) {
            for (Carcass c : map.values()) {
                if (c.chunk() == chunk) {
                    out.add(c);
                }
            }
        }
        return out;
    }

    /** The live carcass nearest the position within the radius, or null. */
    @Nullable
    public static Carcass nearest(ServerLevel level, Vec3 pos, double radius) {
        Map<Long, Carcass> map = BY_LEVEL.get(level);
        if (map == null) {
            return null;
        }
        Carcass best = null;
        double bestD = radius * radius;
        for (Carcass c : map.values()) {
            double d = c.pos.distanceToSqr(pos);
            if (d <= bestD) {
                bestD = d;
                best = c;
            }
        }
        return best;
    }

    public static long made() {
        return made;
    }

    /** Tests: a signal length for carcasses made from now on (-1 for the data's). */
    public static void setSignalOverride(int ticks) {
        signalOverride = ticks;
    }

    /** Clears every carcass (tests; queued end items find nothing and end). */
    public static void reset() {
        BY_LEVEL.values().forEach(m -> m.values().forEach(Carcasses::cancelEnd));
        BY_LEVEL.clear();
        made = 0;
    }

    /** Volume of a bounding box, for ordering scavengers by body. */
    static double volume(AABB box) {
        return box.getXsize() * box.getYsize() * box.getZsize();
    }
}
