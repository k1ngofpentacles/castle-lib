package dev.movingcastle.castlelib.anim;

import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * lq-378: what each entity holds, as the client knows it: entity id -> hold-signal id -> end tick (start + duration). Pure (no
 * client classes), so tests reach it. A release (duration 0) clears the entry; an entry past its end is dropped when read, so
 * there is no tick work. Not thread safe: the client thread only.
 */
public final class HoldLedger {
    private static final int PRUNE_AT = 64;
    private final Map<Integer, Map<ResourceLocation, Long>> held = new HashMap<>();

    /** Records one delivered entry of a signal registered {@code hold}: {@code duration} 0 releases it. */
    public void record(int entityId, ResourceLocation signal, long start, int duration, long now) {
        if (duration <= 0) {
            Map<ResourceLocation, Long> m = held.get(entityId);
            if (m != null) {
                m.remove(signal);
                if (m.isEmpty()) held.remove(entityId);
            }
            return;
        }
        long end = start + duration;
        if (end <= now) return; // already over
        if (held.size() >= PRUNE_AT) prune(now);
        held.computeIfAbsent(entityId, k -> new HashMap<>(2)).put(signal, end);
    }

    /** True while {@code entityId} holds {@code signal} ({@code now} < end); an expired entry is removed. */
    public boolean holds(int entityId, ResourceLocation signal, long now) {
        Map<ResourceLocation, Long> m = held.get(entityId);
        if (m == null) return false;
        Long end = m.get(signal);
        if (end == null) return false;
        if (now < end) return true;
        m.remove(signal);
        if (m.isEmpty()) held.remove(entityId);
        return false;
    }

    private void prune(long now) {
        for (Iterator<Map<ResourceLocation, Long>> it = held.values().iterator(); it.hasNext(); ) {
            Map<ResourceLocation, Long> m = it.next();
            m.values().removeIf(end -> end <= now);
            if (m.isEmpty()) it.remove();
        }
    }

    public void clear() {
        held.clear();
    }

    /** Entities with a recorded hold (tests). */
    public int size() {
        return held.size();
    }
}
