package dev.movingcastle.castlelib.rig;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.movingcastle.castlelib.rig.math.RigChain;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One skeleton file ({@code assets/<ns>/rig/skeletons/<layer_path>.json}, bone chain part 1) as an immutable model:
 * bones keyed by part path, each with its far end and an ordered, root-out hinge list with angle ranges in degrees on
 * the {@code joints.json} channels (bend_x, bend_z, twist). Format of record: {@code docs/design/castle-lib-bone-chain-build.md}
 * section 1. Common code: Gson, slf4j and java.* only, no Minecraft classes.
 *
 * <p>Lenient: unknown keys are ignored, the zone keys per hinge ({@code zone_px, weights, twist_share, bulge}) and the bone's
 * {@code seat} flag are read into records (nothing draws from them yet), {@code taper} stays reserved, a bad bone is skipped with one WARN and the others load. A file whose {@code space} or
 * {@code angles} is not {@code "modelpart"} is refused whole with one WARN ({@link #refused()}).
 */
public final class RigSkeleton {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib/rig_skeleton");
    public static final String MODELPART = "modelpart";
    /** Hinge slots as {@link RigJoints.Channel#hingeSlot()}: 0 bend_x, 1 bend_z, 2 twist. */
    private static final int SLOTS = 3;

    private final String source;
    private final boolean refused;
    private final Map<String, Bone> bones;
    private final List<String> warnings;

    private RigSkeleton(String source, boolean refused, Map<String, Bone> bones, List<String> warnings) {
        this.source = source;
        this.refused = refused;
        this.bones = Collections.unmodifiableMap(bones);
        this.warnings = Collections.unmodifiableList(warnings);
    }

    public String source() {
        return source;
    }

    /** True when the whole file was refused (wrong {@code space} or {@code angles}, or not an object). */
    public boolean refused() {
        return refused;
    }

    /** Bones by part path, in file order. */
    public Map<String, Bone> bones() {
        return bones;
    }

    public Bone bone(String path) {
        return bones.get(path);
    }

    /** Every WARN this parse logged, in order (one per refused file or skipped bone). */
    public List<String> warnings() {
        return warnings;
    }

    /** {@link Bone#clamp} of the bone at {@code path}; throws IllegalArgumentException on an unknown path. */
    public float clamp(String path, int hinge, RigJoints.Channel channel, float value) {
        Bone b = bones.get(path);
        if (b == null) throw new IllegalArgumentException("no bone " + path + " in " + source);
        return b.clamp(hinge, channel, value);
    }

    /** One hinge's ranges, degrees: {@code [slot][0 = min, 1 = max]}. A locked channel is [0, 0]. */
    public record Hinge(float atPx, float[][] ranges, Zone zone) {
        public Hinge(float atPx, float[][] ranges) {
            this(atPx, ranges, null);
        }

        public float min(int slot) {
            return ranges[slot][0];
        }

        public float max(int slot) {
            return ranges[slot][1];
        }
    }

    /**
     * A hinge's bend-zone keys (smooth joints spec sections 2 to 4): {@code rootPx} / {@code farPx} from {@code zone_px}
     * (one number = both sides; NaN when the hinge gives none), {@code weights} (empty = even), {@code twistShare} (NaN =
     * absent), {@code bulge} (0 = absent). Present only when the hinge carries at least one of the keys; {@code taper} stays
     * reserved. Nothing draws from it yet. PROVISIONAL(smooth-joints).
     */
    public record Zone(float rootPx, float farPx, List<Float> weights, float twistShare, float bulge) {
    }

    /** One bone: a part path, its far end along ModelPart Y and the root-out hinges. */
    public static final class Bone {
        private final String path;
        private final boolean farIsMaxY;
        private final Hinge[] hinges;
        private final boolean seat;

        Bone(String path, boolean farIsMaxY, Hinge[] hinges) {
            this(path, farIsMaxY, hinges, false);
        }

        Bone(String path, boolean farIsMaxY, Hinge[] hinges, boolean seat) {
            this.path = path;
            this.farIsMaxY = farIsMaxY;
            this.hinges = hinges;
            this.seat = seat;
        }

        /** The bone's {@code seat} flag: true when the file opts the bone in to a seated root (spec section 8). */
        public boolean seat() {
            return seat;
        }

        public String path() {
            return path;
        }

        /** {@code far: "+y"} (the cube's max Y end is far: today's {@code farIsMaxY = true}). */
        public boolean farIsMaxY() {
            return farIsMaxY;
        }

        public int hingeCount() {
            return hinges.length;
        }

        public Hinge hinge(int i) {
            return hinges[i];
        }

        /** The {@code at_px} list, root-out (a fresh array: px along the part's Y from the pivot). */
        public float[] atPx() {
            float[] out = new float[hinges.length];
            for (int i = 0; i < out.length; i++) out[i] = hinges[i].atPx;
            return out;
        }

        /** {@code value} (degrees) clamped to the hinge's range for {@code channel}. */
        public float clamp(int hinge, RigJoints.Channel channel, float value) {
            if (hinge < 0 || hinge >= hinges.length) throw new IllegalArgumentException("bone " + path + " has no hinge " + hinge);
            if (!channel.hinge) throw new IllegalArgumentException("channel " + channel.id + " is not a hinge channel");
            float[] r = hinges[hinge].ranges[channel.hingeSlot()];
            return Math.max(r[0], Math.min(r[1], value));
        }

        /** The chain for a cube of this extent (part space, px); throws IllegalArgumentException when a hinge is outside it. */
        public RigChain chain(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
            return RigChain.of(minX, minY, minZ, maxX, maxY, maxZ, this);
        }
    }

    /** Parses one skeleton file. Never throws on bad content: a refused file or bad bone is reported by WARN. */
    public static RigSkeleton parse(JsonElement rootEl, String source) {
        List<String> warnings = new ArrayList<>();
        Map<String, Bone> bones = new LinkedHashMap<>();
        if (rootEl == null || !rootEl.isJsonObject()) {
            return refuse(source, "not a JSON object", warnings);
        }
        JsonObject root = rootEl.getAsJsonObject();
        String space = string(root, "space");
        if (!MODELPART.equals(space)) return refuse(source, "space must be \"modelpart\" (is " + space + ")", warnings);
        String angles = string(root, "angles");
        if (!MODELPART.equals(angles)) {
            return refuse(source, "angles must be \"modelpart\" (is " + angles + "): convert the ranges from sheet space first",
                    warnings);
        }
        JsonElement be = root.get("bones");
        if (be != null && be.isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : be.getAsJsonObject().entrySet()) {
                try {
                    bones.put(e.getKey(), bone(e.getKey(), e.getValue()));
                } catch (IllegalArgumentException ex) {
                    warn(warnings, source, "bone " + e.getKey() + " skipped: " + ex.getMessage());
                }
            }
        } else if (be != null) {
            warn(warnings, source, "\"bones\" is not an object; no bones loaded");
        }
        return new RigSkeleton(source, false, bones, warnings);
    }

    private static RigSkeleton refuse(String source, String why, List<String> warnings) {
        warn(warnings, source, "skeleton file refused: " + why);
        return new RigSkeleton(source, true, new LinkedHashMap<>(), warnings);
    }

    private static void warn(List<String> warnings, String source, String message) {
        String line = source + ": " + message;
        warnings.add(line);
        LOGGER.warn("[castlelib rig] {}", line);
    }

    private static Bone bone(String path, JsonElement el) {
        if (path.isEmpty()) throw new IllegalArgumentException("empty part path");
        if (!el.isJsonObject()) throw new IllegalArgumentException("not an object");
        JsonObject o = el.getAsJsonObject();
        String far = string(o, "far");
        boolean farMax;
        if ("+y".equals(far)) farMax = true;
        else if ("-y".equals(far)) farMax = false;
        else throw new IllegalArgumentException("far must be \"+y\" or \"-y\" (is " + far + ")");
        JsonElement he = o.get("hinges");
        if (he == null || !he.isJsonArray()) throw new IllegalArgumentException("hinges missing or not an array");
        JsonArray arr = he.getAsJsonArray();
        if (arr.size() < 1 || arr.size() > RigChain.MAX_HINGES)
            throw new IllegalArgumentException("a bone holds 1 to " + RigChain.MAX_HINGES + " hinges (has " + arr.size() + ")");
        JsonObject defaults = o.has("defaults") && o.get("defaults").isJsonObject() ? o.getAsJsonObject("defaults") : null;
        Hinge[] hinges = new Hinge[arr.size()];
        float last = Float.NaN;
        for (int i = 0; i < hinges.length; i++) {
            if (!arr.get(i).isJsonObject()) throw new IllegalArgumentException("hinge " + i + " is not an object");
            JsonObject h = arr.get(i).getAsJsonObject();
            JsonElement at = h.get("at_px");
            if (at == null || !at.isJsonPrimitive() || !at.getAsJsonPrimitive().isNumber())
                throw new IllegalArgumentException("hinge " + i + " has no numeric at_px");
            float atPx = at.getAsFloat();
            if (Float.isNaN(atPx) || Float.isInfinite(atPx)) throw new IllegalArgumentException("hinge " + i + " at_px not finite");
            if (i > 0 && (farMax ? atPx <= last : atPx >= last))
                throw new IllegalArgumentException("hinges must run root-out (" + (farMax ? "increasing" : "decreasing")
                        + " at_px for far " + far + "): hinge " + i);
            last = atPx;
            float[][] ranges = new float[SLOTS][];
            ranges[RigJoints.Channel.BEND_X.hingeSlot()] = range(h, defaults, "bend_x", i);
            ranges[RigJoints.Channel.BEND_Z.hingeSlot()] = range(h, defaults, "bend_z", i);
            ranges[RigJoints.Channel.TWIST.hingeSlot()] = range(h, defaults, "twist", i);
            hinges[i] = new Hinge(atPx, ranges, zone(h, i));
        }
        boolean seat = false;
        if (o.has("seat")) {
            JsonElement s = o.get("seat");
            if (!s.isJsonPrimitive() || !s.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("seat must be true or false");
            seat = s.getAsBoolean();
        }
        return new Bone(path, farMax, hinges, seat);
    }

    /** The hinge's zone keys, or null when it has none. */
    private static Zone zone(JsonObject h, int index) {
        if (!h.has("zone_px") && !h.has("weights") && !h.has("twist_share") && !h.has("bulge")) return null;
        float root = Float.NaN, far = Float.NaN;
        if (h.has("zone_px")) {
            JsonElement z = h.get("zone_px");
            if (z.isJsonArray()) {
                if (z.getAsJsonArray().size() != 2) throw new IllegalArgumentException("hinge " + index + " zone_px must be a number or [root, far]");
                root = nonNegative(z.getAsJsonArray().get(0), index, "zone_px");
                far = nonNegative(z.getAsJsonArray().get(1), index, "zone_px");
            } else {
                root = far = nonNegative(z, index, "zone_px");
            }
        }
        List<Float> weights = new ArrayList<>();
        if (h.has("weights")) {
            JsonElement w = h.get("weights");
            if (!w.isJsonArray()) throw new IllegalArgumentException("hinge " + index + " weights is not an array");
            for (JsonElement e : w.getAsJsonArray()) {
                float v = number(e, index, "weights");
                if (v <= 0) throw new IllegalArgumentException("hinge " + index + " weights must be positive");
                weights.add(v);
            }
        }
        float share = Float.NaN;
        if (h.has("twist_share")) {
            share = number(h.get("twist_share"), index, "twist_share");
            if (share < 0 || share > 1) throw new IllegalArgumentException("hinge " + index + " twist_share must be 0..1");
        }
        float bulge = h.has("bulge") ? nonNegative(h.get("bulge"), index, "bulge") : 0F;
        return new Zone(root, far, List.copyOf(weights), share, bulge);
    }

    private static float nonNegative(JsonElement e, int index, String key) {
        float f = number(e, index, key);
        if (f < 0) throw new IllegalArgumentException("hinge " + index + " " + key + " must not be negative");
        return f;
    }

    /** The hinge's own range, else the bone default, else locked [0, 0]. */
    private static float[] range(JsonObject hinge, JsonObject defaults, String key, int index) {
        JsonElement r = hinge.get(key);
        if (r == null && defaults != null) r = defaults.get(key);
        if (r == null) return new float[]{0F, 0F};
        if (!r.isJsonArray() || r.getAsJsonArray().size() != 2) throw new IllegalArgumentException("hinge " + index + " " + key + " is not [min, max]");
        JsonArray a = r.getAsJsonArray();
        float lo = number(a.get(0), index, key), hi = number(a.get(1), index, key);
        if (lo > hi) throw new IllegalArgumentException("hinge " + index + " " + key + " min above max");
        return new float[]{lo, hi};
    }

    private static float number(JsonElement e, int index, String key) {
        if (!e.isJsonPrimitive() || !((JsonPrimitive) e).isNumber()) throw new IllegalArgumentException("hinge " + index + " " + key + " holds a non-number");
        float f = e.getAsFloat();
        if (Float.isNaN(f) || Float.isInfinite(f)) throw new IllegalArgumentException("hinge " + index + " " + key + " not finite");
        return f;
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }
}
