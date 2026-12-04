package dev.movingcastle.castlelib.client.rig;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Rig P4b: named 0..1 pose states that {@link PoseModifier}s read (a mod registers a {@link StateSource}; Castle Lib ships
 * none). A value is clamped to 0..1 (NaN and an unknown id read 0). Each source is read at most once per entity per frame:
 * the cache key is the entity id, {@code level.getGameTime()} and the bits of the partial tick, with no frame listener.
 * The cache is a fixed 16-slot table per source (a collision only costs a re-read), so nothing grows. A source that throws
 * logs one WARN and reads 0 until it is registered again. Client render thread; {@link #clear()} runs on logout.
 */
public final class PoseStates {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static final int SLOTS = 16;
    private static final Map<ResourceLocation, Holder> SOURCES = new ConcurrentHashMap<>();

    private PoseStates() {
    }

    /** A state's value for an entity, 0..1. */
    @FunctionalInterface
    public interface StateSource {
        float value(LivingEntity e, float partialTick);
    }

    private static final class Holder {
        final ResourceLocation id;
        final StateSource source;
        boolean failed;
        final int[] entity = new int[SLOTS];
        final long[] time = new long[SLOTS];
        final int[] bits = new int[SLOTS];
        final float[] value = new float[SLOTS];
        final boolean[] valid = new boolean[SLOTS];

        Holder(ResourceLocation id, StateSource source) {
            this.id = id;
            this.source = source;
        }
    }

    /** Registers (or replaces, which clears a failure) the source for an id. */
    public static void register(ResourceLocation id, StateSource source) {
        SOURCES.put(id, new Holder(id, source));
    }

    public static void unregister(ResourceLocation id) {
        SOURCES.remove(id);
    }

    /** True when a source is registered under the id (the animation lint checks state rows against it). */
    public static boolean isRegistered(ResourceLocation id) {
        return SOURCES.containsKey(id);
    }

    /** The state's value for the entity this frame, clamped to 0..1; 0 for an unknown id. */
    public static float value(ResourceLocation id, LivingEntity e, float partialTick) {
        Holder h = SOURCES.get(id);
        if (h == null || h.failed) return 0F;
        int slot = e.getId() & (SLOTS - 1);
        long time = e.level().getGameTime();
        int bits = Float.floatToIntBits(partialTick);
        if (h.valid[slot] && h.entity[slot] == e.getId() && h.time[slot] == time && h.bits[slot] == bits) return h.value[slot];
        float v;
        try {
            v = h.source.value(e, partialTick);
        } catch (Throwable t) {
            h.failed = true;
            LOGGER.warn("[castlelib] rig pose state {} failed; it reads 0 until it is registered again", h.id, t);
            return 0F;
        }
        v = v != v ? 0F : Math.max(0F, Math.min(1F, v));
        h.valid[slot] = true;
        h.entity[slot] = e.getId();
        h.time[slot] = time;
        h.bits[slot] = bits;
        h.value[slot] = v;
        return v;
    }

    /** Drops every cached value (logout: entity ids repeat in a new world). Sources stay registered. */
    public static void clear() {
        for (Holder h : SOURCES.values()) java.util.Arrays.fill(h.valid, false);
    }
}
