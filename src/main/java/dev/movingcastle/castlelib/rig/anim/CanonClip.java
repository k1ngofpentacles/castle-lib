package dev.movingcastle.castlelib.rig.anim;

import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.rig.RigJoints;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Canon T4: a clip exported from the Blender rig (tools/rig-blender, the {@code canon} block names its source) shipped as data in
 * {@code assets/castlelib/rig/canon/<name>.json} and read as an ordinary {@link AnimClipDef} (the format is the clip format; nothing new).
 * Pure and common (no Minecraft class). The file is read from the jar (as {@link RigJoints#loadBundled()}), so every reader sees the same rows; a
 * pack override is not read. (Lifted from the parked canon T4 part A module patch, docs/lanes/parked/castle-lib-t4a-partial-1000-module.patch.)
 *
 * <p>Sampling by channel ({@link #value}) allocates nothing and shares no scratch array, so the client thread and the integrated server thread may
 * both read it.
 */
public final class CanonClip {
    /** The directory of the canon clips inside the jar. */
    public static final String DIR = "/assets/castlelib/rig/canon/";

    private static final Map<String, CanonClip> CACHE = new ConcurrentHashMap<>();

    private final AnimClipDef def;
    private final RigJoints joints;

    private CanonClip(AnimClipDef def, RigJoints joints) {
        this.def = def;
        this.joints = joints;
    }

    /** The clip {@code name} ({@code canon/<name>.json}) from the jar, parsed once. Throws IllegalStateException when it is missing or refused. */
    public static CanonClip bundled(String name) {
        return CACHE.computeIfAbsent(name, CanonClip::load);
    }

    /** Names that failed to load: one WARN each, never retried (a broken jar is not mended at run time). */
    private static final java.util.Set<String> FAILED = ConcurrentHashMap.newKeySet();
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("castlelib");
    /** How many loads were attempted (tests: a failure is tried once, not per call). */
    public static final java.util.concurrent.atomic.AtomicInteger LOAD_ATTEMPTS = new java.util.concurrent.atomic.AtomicInteger();

    /**
     * {@link #bundled} that never throws: a missing or refused file logs one WARN and gives null, and the failure is remembered so later calls return
     * null at once. Callers fall back to the neutral (no lean, vanilla sneak).
     */
    public static CanonClip tryBundled(String name) {
        if (FAILED.contains(name)) return null;
        try {
            LOAD_ATTEMPTS.incrementAndGet();
            return bundled(name);
        } catch (RuntimeException e) {
            if (FAILED.add(name)) LOGGER.warn("[castlelib] canon clip '{}' is unusable ({}); its feature stays off (no lean / vanilla sneak)", name, e.getMessage());
            return null;
        }
    }

    private static CanonClip load(String name) {
        String path = DIR + name + ".json";
        RigJoints joints = RigJoints.loadBundled();
        try (InputStream in = CanonClip.class.getResourceAsStream(path)) {
            if (in == null) throw new IllegalStateException(path + " is missing from the jar");
            try (var r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                AnimClipDef def = AnimClipDef.parse(JsonParser.parseReader(r), joints, path, true, null);
                if (def == null) throw new IllegalStateException(path + " was refused (strict parse; see the WARN above)");
                return new CanonClip(def, joints);
            }
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + path, e);
        }
    }

    public AnimClipDef def() {
        return def;
    }

    /** The joint table this clip was parsed against (the jar's own). */
    public RigJoints joints() {
        return joints;
    }

    /** The channel of {@code joint}/{@code axis} on {@code side} ({@code center}, {@code right}, {@code left}), or -1 when the clip has none. */
    public int channel(String joint, String axis, String side) {
        int code = AnimSide.code(side);
        for (int c = 0; c < def.channelCount(); c++) {
            if (def.joint(c).equals(joint) && def.axis(c).equals(axis) && def.side(c) == code) return c;
        }
        return -1;
    }

    /** The value of channel {@code c} at clip time {@code t} ticks (linear between keys, held outside them). No allocation. */
    public float value(int c, double t) {
        return def.sampleChannel(c, t);
    }
}
