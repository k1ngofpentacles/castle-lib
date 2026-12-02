package dev.movingcastle.castlelib.client.rig;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;

/**
 * Bone chain part 3 (lq-73): the per-root cache of bone path -> part. The caller resolves a path once (a string walk)
 * and {@link #put}s the answer, a part or null for a bad path; every later call is one hash lookup. A bad path is
 * remembered too and logged once at DEBUG. Pure (no Minecraft classes), render thread only.
 */
public final class RigBonePaths<T> {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private final Map<String, T> found = new HashMap<>();
    private final Map<String, Boolean> bad = new HashMap<>();
    private int resolutions;

    /** True when {@code path} was resolved before (to a part or to nothing). */
    public boolean has(String path) {
        return found.containsKey(path) || bad.containsKey(path);
    }

    /** The part for a resolved path; null for a bad or unresolved path. */
    public T get(String path) {
        return found.get(path);
    }

    /** Stores the one resolution of {@code path}: {@code part} null = bad path (one DEBUG). */
    public void put(String path, T part) {
        resolutions++;
        if (part != null) {
            found.put(path, part);
        } else {
            bad.put(path, Boolean.TRUE);
            LOGGER.debug("[castlelib] rig: bone path '{}' is not a bone of this skeleton layer; ignored", path);
        }
    }

    /** How many paths were resolved (the walk ran) so far. */
    public int resolutions() {
        return resolutions;
    }
}
