package dev.movingcastle.castlelib.rig;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The joint table {@code castlelib:rig/joints.json} (rig T1) as an immutable model (rig T2). Common code: Gson and
 * java.* only, no client classes. The client publishes the resource-pack copy through
 * {@code client.rig.RigJointsReloader}; {@link #loadBundled()} reads the copy inside the jar (tests, fallback).
 *
 * <p>Conversion (file {@code conventions}): channel value = sign * anatomical value, in radians for angle channels and in
 * px for {@code shift_y}; on the LEFT side the channels in {@code mirror_flip} change sign. Signs are written for the
 * right side and for single parts (side {@code center}).
 */
public final class RigJoints {
    public static final String RESOURCE = "/assets/castlelib/rig/joints.json";
    public static final String RIGHT = "right";
    public static final String LEFT = "left";
    public static final String CENTER = "center";

    /** Channels of the table (file {@code conventions.channels}). */
    public enum Channel {
        X_ROT("xRot", false), Y_ROT("yRot", false), Z_ROT("zRot", false), SHIFT_Y("shift_y", false),
        BEND_X("bend_x", true), BEND_Z("bend_z", true), TWIST("twist", true),
        /** twist chain A1: a turn about the part's own length, applied at run time ({@code RigRoll}); not a vanilla field, not a hinge. */
        ROLL("roll", false),
        /** twist chain C: pivot translation along z in px (the shoulder glide); the face looks along -z, so forward is negative. */
        SHIFT_Z("shift_z", false),
        /** animation batch 0: the whole-body root joint (never a model part, never a hinge): shifts in px, rotations in radians. Appended last: {@code RigPoseLimits.bit} counts 9 channels per part. */
        ROOT_SHIFT_X("root_shift_x", false), ROOT_SHIFT_Y("root_shift_y", false), ROOT_SHIFT_Z("root_shift_z", false),
        ROOT_YAW("root_yaw", false), ROOT_PITCH("root_pitch", false), ROOT_ROLL("root_roll", false);

        public final String id;
        /** A hinge channel (bend_x, bend_z, twist): stored per hinge, not a vanilla part field. */
        public final boolean hinge;

        Channel(String id, boolean hinge) {
            this.id = id;
            this.hinge = hinge;
        }

        public static Channel byId(String id) {
            for (Channel c : values()) {
                if (c.id.equals(id)) return c;
            }
            throw new IllegalArgumentException("unknown channel " + id);
        }

        /** A root channel (the {@code root} joint's six axes): on no model part. */
        public boolean isRoot() {
            return ordinal() >= ROOT_SHIFT_X.ordinal();
        }

        /** Slot of a hinge channel in a hinge triple (bend_x, bend_z, twist); -1 for the vanilla channels. */
        public int hingeSlot() {
            return switch (this) {
                case BEND_X -> 0;
                case BEND_Z -> 1;
                case TWIST -> 2;
                default -> -1;
            };
        }
    }

    /** One anatomical axis of a joint. {@code mirrorFlip}: the channel changes sign on the left side. */
    public record Axis(String id, String negative, Channel channel, int sign, double min, double max, boolean px,
                       boolean mirrorFlip, boolean free) {
        /**
         * PROVISIONAL(dodge-roll-v1): {@code free} (joints.json {@code "free": true}) marks an axis with no range: it is exempt from
         * {@code clampSet} and the soft limit (the root's rotations turn right over); min and max stay for the lint's information.
         */
        /** Anatomical value (degrees, or px for shift_y) to the channel value (radians, or px) on {@code side}. */
        public float toChannel(String side, double value) {
            double v = sign * value;
            if (mirrorFlip && LEFT.equals(side)) v = -v;
            return (float) (px ? v : Math.toRadians(v));
        }

        /** The inverse of {@link #toChannel}. */
        public double fromChannel(String side, float channelValue) {
            double v = px ? channelValue : Math.toDegrees(channelValue);
            if (mirrorFlip && LEFT.equals(side)) v = -v;
            return sign * v;
        }
    }

    /**
     * Twist chain B: a hinge joint whose value is the WHOLE value of several hinges (the back). {@code hinges}: px of each
     * hinge, root out; {@code zones}: the {@code zones} key of each; {@code twist}, {@code bendX}, {@code bendZ}: the share
     * of the whole value each hinge takes (each sums to 1). The joint's value is stored in hinge 0 of its part and spread
     * over the hinges by {@code RigChain.expand}.
     */
    public record Spread(List<Float> hinges, List<String> zones, List<Float> twist, List<Float> bendX, List<Float> bendZ) {
    }

    /**
     * A twist joint's cap (0.8.11, lq-310 refined): the mesh draws the part of the joint's twist within +-{@code deg} on
     * the hinge {@code hinge} (spread over that hinge's twist span), the rest on the joint's {@code twist_hinge}.
     */
    public record TwistCap(String hinge, float deg) {
    }

    /**
     * One joint. {@code seam}: a hinge that cuts its part into separate rigid pieces (the wrist; see joints.json
     * {@code conventions.seam}). {@code twistHinge}: for a twist joint, the id of the hinge whose twist slot it writes
     * (null = the part's first hinge). {@code parts}: side ({@code right}, {@code left} or {@code center}) to the part names it moves, base part
     * first, overlays after. {@code hingePx} is NaN for joints that are not hinges.
     */
    public record Joint(String id, String kind, float hingePx, Map<String, List<String>> parts, List<Axis> axes,
                        Spread spread, boolean seam, String twistHinge, TwistCap twistCap) {
        public Joint(String id, String kind, float hingePx, Map<String, List<String>> parts, List<Axis> axes) {
            this(id, kind, hingePx, parts, axes, null, false, null, null);
        }

        public Joint(String id, String kind, float hingePx, Map<String, List<String>> parts, List<Axis> axes, Spread spread) {
            this(id, kind, hingePx, parts, axes, spread, false, null, null);
        }

        public Joint(String id, String kind, float hingePx, Map<String, List<String>> parts, List<Axis> axes, Spread spread,
                     boolean seam, String twistHinge) {
            this(id, kind, hingePx, parts, axes, spread, seam, twistHinge, null);
        }

        public Axis axis(String axisId) {
            for (Axis a : axes) {
                if (a.id.equals(axisId)) return a;
            }
            return null;
        }

        public boolean sided() {
            return !parts.containsKey(CENTER);
        }
    }

    /**
     * One entry of the file's {@code rules}: {@code coupled_limit} (the {@code then} / {@code else} max applies to
     * {@code thenJoint.thenAxis} by whether {@code whenJoint.whenAxis} {@code whenOp} {@code whenValue}) or
     * {@code ellipse} (the two {@code axes} of {@code joint} jointly, each limit taken on the side its value falls on).
     * Fields a type does not use are null / NaN.
     */
    public record Rule(String id, String type, String joint, List<String> axes, String whenJoint, String whenAxis,
                       String whenOp, double whenValue, String thenJoint, String thenAxis, double thenMax,
                       double elseMax, boolean sameSide) {
    }

    /**
     * One bend zone (file {@code zones.<joint>}, smooth joints spec section 8): {@code rootPx} / {@code farPx} the zone's
     * length each side of the hinge, {@code steps} rings steps, {@code bulge}, {@code twistShare} (NaN = absent),
     * {@code extraRingsPx}, {@code weights} (empty = even), {@code twistFromPx}/{@code twistToPx} (NaN = absent).
     * PROVISIONAL(smooth-joints). Nothing draws from it yet (part 2).
     */
    public record Zone(float rootPx, float farPx, int steps, float bulge, float twistShare, List<Float> extraRingsPx,
                       List<Float> weights, float twistFromPx, float twistToPx) {
    }

    /**
     * One seat (file {@code seats.<shoulder|hip>}): the zone each side of the part's origin plus the absorb range, the
     * dead band and the snap, all degrees. PROVISIONAL(smooth-joints).
     */
    public record Seat(float rootPx, float farPx, int steps, float absorbFromDeg, float absorbToDeg, float deadBandFromDeg,
                       float deadBandToDeg, float snapDeg, float twistFromPx, float twistToPx, boolean firstPerson) {
    }

    /** {@code seats.players}: which players get the seat mesh. */
    public record SeatPlayers(float withinBlocks, int nearest, float fadeBlocks) {
    }

    /** {@code zone_lod}: where the smooth mesh gives way to the lean one, with hysteresis. */
    public record ZoneLod(float smoothWithinBlocks, float hysteresisBlocks) {
    }

    // PROVISIONAL(smooth-joints): a missing optional key in seats.players / zone_lod takes the spec's value.
    private static final float DEFAULT_WITHIN = 24F, DEFAULT_FADE = 2F, DEFAULT_HYSTERESIS = 2F;
    private static final int DEFAULT_NEAREST = 16;
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");

    private final int version;
    private final List<Rule> rules;
    private final Map<String, Joint> joints;
    private final Map<String, List<String>> chains;
    private final Map<String, String> overlayOf;
    private final Set<Channel> mirrorFlip;
    private Map<String, Zone> zones = Map.of();
    private Map<String, Seat> seats = Map.of();
    private SeatPlayers seatPlayers;
    private ZoneLod zoneLod;
    private LimbTaper limbTaper;
    private List<String> warnings = List.of();

    /**
     * 0.8.11 (lq-310): {@code limb_taper}, the slight narrowing of every limb toward its far end. {@code slight} is the
     * share of the real narrowing drawn; each limb gives, per knot (root, each hinge of its chain, end), the real girth
     * ratio as {@code [near, far]} (equal unless the hinge is a seam).
     */
    public record LimbTaper(float slight, Map<String, Limb> limbs) {
        public record Limb(List<String> parts, List<String> chain, Map<String, float[]> girth) {
        }

        /** The limb of base part {@code basePart}, or null. */
        public Limb limbOf(String basePart) {
            for (Limb l : limbs.values()) if (l.parts().contains(basePart)) return l;
            return null;
        }
    }

    /** {@code limb_taper}, or null when the file has none (no narrowing). */
    public LimbTaper limbTaper() {
        return limbTaper;
    }

    /** The bend zones by joint id; empty when the file has no (valid) {@code zones} block. */
    public Map<String, Zone> zones() {
        return zones;
    }

    /** The seats by id ({@code shoulder}, {@code hip}); empty when absent or invalid. */
    public Map<String, Seat> seats() {
        return seats;
    }

    /** {@code seats.players}, or null when absent or invalid (seats off). */
    public SeatPlayers seatPlayers() {
        return seatPlayers;
    }

    /** {@code zone_lod}, or null when absent or invalid (smooth meshes disabled). */
    public ZoneLod zoneLod() {
        return zoneLod;
    }

    /** The WARNs the smooth-joint blocks logged while parsing (one per bad block). */
    public List<String> warnings() {
        return warnings;
    }

    private RigJoints(int version, Map<String, Joint> joints, Map<String, List<String>> chains, Map<String, String> overlayOf,
                      Set<Channel> mirrorFlip, List<Rule> rules) {
        this.version = version;
        this.rules = rules;
        this.joints = joints;
        this.chains = chains;
        this.overlayOf = overlayOf;
        this.mirrorFlip = mirrorFlip;
    }

    public int version() {
        return version;
    }

    /** The coupled and ellipse rules, in file order. */
    public List<Rule> rules() {
        return rules;
    }

    /** Joints in file order. */
    public Map<String, Joint> joints() {
        return joints;
    }

    public Joint joint(String id) {
        return joints.get(id);
    }

    /** Base part to its hinge joints, root-out (file order). */
    public Map<String, List<String>> chains() {
        return chains;
    }

    public Map<String, String> overlayOf() {
        return overlayOf;
    }

    public Set<Channel> mirrorFlip() {
        return mirrorFlip;
    }

    /**
     * The hinge a joint's hinge channels write on {@code part}: the joint's index in the part's chain; a {@code twist}
     * joint (forearm) has no hinge of its own and turns the segments below the part's first hinge, so it takes hinge 0
     * (RigMath applies a hinge's twist to everything beyond it); with {@code twist_hinge} (the forearm: the wrist) it takes
     * that hinge's index instead. -1 if the part has no such hinge.
     */
    public int hingeIndex(String part, String jointId) {
        List<String> chain = chains.get(part);
        if (chain == null || chain.isEmpty()) return -1;
        int i = chain.indexOf(jointId);
        if (i >= 0) return i;
        Joint j = joints.get(jointId);
        if (j == null || !"twist".equals(j.kind)) return -1;
        // twist_hinge names a hinge of this part's chain; a table whose part lacks it falls back to the old rule (the
        // first hinge) instead of -1, which the callers refuse with an exception (a bad resource pack never crashes)
        if (j.twistHinge() != null) return Math.max(0, chain.indexOf(j.twistHinge()));
        return 0;
    }

    /** The index in {@code part}'s chain of the cap hinge of twist joint {@code jointId} (its {@code twist_cap.hinge}); -1 when none. */
    public int capHingeIndex(String part, String jointId) {
        List<String> chain = chains.get(part);
        Joint j = joints.get(jointId);
        if (chain == null || j == null || j.twistCap() == null) return -1;
        return chain.indexOf(j.twistCap().hinge());
    }

    /** The spread joint of {@code part}'s chain (twist chain B: the back), or null when the part has none. */
    public Joint spreadJoint(String part) {
        List<String> chain = chains.get(part);
        if (chain == null) return null;
        for (String id : chain) {
            Joint j = joints.get(id);
            if (j != null && j.spread() != null) return j;
        }
        return null;
    }

    /** Anatomical degrees (or px) to the channel value; throws on an unknown joint, axis or side. */
    public float channelValue(String jointId, String axisId, String side, double value) {
        Joint j = joints.get(jointId);
        if (j == null) throw new IllegalArgumentException("unknown joint " + jointId);
        Axis a = j.axis(axisId);
        if (a == null) throw new IllegalArgumentException("joint " + jointId + " has no axis " + axisId);
        if (!j.parts.containsKey(side)) throw new IllegalArgumentException("joint " + jointId + " has no side " + side);
        return a.toChannel(side, value);
    }

    /** The table inside the Castle Lib jar. */
    public static RigJoints loadBundled() {
        try (InputStream in = RigJoints.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException(RESOURCE + " is missing from the jar");
            try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                return parse(JsonParser.parseReader(r), RESOURCE);
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException("cannot read " + RESOURCE, e);
        }
    }

    /** Parses the table; throws IllegalArgumentException naming {@code source} on a malformed file. */
    public static RigJoints parse(JsonElement rootEl, String source) {
        try {
            JsonObject root = rootEl.getAsJsonObject();
            int version = root.has("version") ? root.get("version").getAsInt() : 0;
            JsonObject conv = root.getAsJsonObject("conventions");
            Set<Channel> flip = new HashSet<>();
            for (JsonElement e : conv.getAsJsonArray("mirror_flip")) flip.add(Channel.byId(e.getAsString()));
            Set<Channel> mirrorFlip = Collections.unmodifiableSet(flip);

            Map<String, String> overlay = new LinkedHashMap<>();
            if (root.has("overlay_of")) {
                for (var e : root.getAsJsonObject("overlay_of").entrySet()) overlay.put(e.getKey(), e.getValue().getAsString());
            }
            Map<String, List<String>> chains = new LinkedHashMap<>();
            for (var e : root.getAsJsonObject("chains").entrySet()) chains.put(e.getKey(), strings(e.getValue().getAsJsonArray()));

            Map<String, Joint> joints = new LinkedHashMap<>();
            for (var je : root.getAsJsonObject("joints").entrySet()) {
                JsonObject j = je.getValue().getAsJsonObject();
                String kind = j.get("kind").getAsString();
                float hingePx = j.has("hinge_px") ? j.get("hinge_px").getAsFloat() : Float.NaN;
                Map<String, List<String>> parts = new LinkedHashMap<>();
                for (var pe : j.getAsJsonObject("parts").entrySet()) parts.put(pe.getKey(), strings(pe.getValue().getAsJsonArray()));
                List<Axis> axes = new ArrayList<>();
                for (JsonElement ae : j.getAsJsonArray("axes")) {
                    JsonObject a = ae.getAsJsonObject();
                    Channel ch = Channel.byId(a.get("channel").getAsString());
                    boolean px = a.has("unit") && "px".equals(a.get("unit").getAsString());
                    axes.add(new Axis(a.get("id").getAsString(), a.has("negative") ? a.get("negative").getAsString() : null,
                            ch, a.get("sign").getAsInt(), a.get("min").getAsDouble(), a.get("max").getAsDouble(), px,
                            flip.contains(ch), a.has("free") && a.get("free").getAsBoolean()));
                }
                checkRootKind(je.getKey(), kind, axes, parts);
                Spread spread = j.has("spread") ? parseSpread(j.getAsJsonObject("spread")) : null;
                boolean seam = false;
                if (j.has("seam")) {
                    JsonElement f = j.get("seam");
                    if (!f.isJsonPrimitive() || !f.getAsJsonPrimitive().isBoolean())
                        throw new IllegalArgumentException(je.getKey() + ": seam must be true or false");
                    seam = f.getAsBoolean();
                    if (seam && !"hinge".equals(kind)) throw new IllegalArgumentException(je.getKey() + ": seam is only for a hinge joint");
                    if (seam && spread != null) throw new IllegalArgumentException(je.getKey() + ": a spread joint cannot be a seam");
                }
                String twistHinge = null;
                if (j.has("twist_hinge")) {
                    JsonElement f = j.get("twist_hinge");
                    if (!f.isJsonPrimitive() || !f.getAsJsonPrimitive().isString())
                        throw new IllegalArgumentException(je.getKey() + ": twist_hinge must be a joint id");
                    if (!"twist".equals(kind)) throw new IllegalArgumentException(je.getKey() + ": twist_hinge is only for a twist joint");
                    twistHinge = f.getAsString();
                }
                TwistCap twistCap = null;
                if (j.has("twist_cap")) {
                    JsonElement f = j.get("twist_cap");
                    if (!f.isJsonObject()) throw new IllegalArgumentException(je.getKey() + ": twist_cap must be {hinge, deg}");
                    JsonObject c = f.getAsJsonObject();
                    if (!"twist".equals(kind)) throw new IllegalArgumentException(je.getKey() + ": twist_cap is only for a twist joint");
                    if (twistHinge == null) throw new IllegalArgumentException(je.getKey() + ": twist_cap needs twist_hinge");
                    if (!c.has("hinge") || !c.get("hinge").isJsonPrimitive() || !c.get("hinge").getAsJsonPrimitive().isString())
                        throw new IllegalArgumentException(je.getKey() + ": twist_cap.hinge must be a joint id");
                    if (!c.has("deg") || !c.get("deg").isJsonPrimitive() || !c.get("deg").getAsJsonPrimitive().isNumber())
                        throw new IllegalArgumentException(je.getKey() + ": twist_cap.deg must be a number");
                    float deg = c.get("deg").getAsFloat();
                    double widest = 0;
                    for (Axis a : axes) {
                        if (a.channel() == Channel.TWIST) widest = Math.max(widest, Math.max(Math.abs(a.min()), Math.abs(a.max())));
                    }
                    if (!(deg > 0F) || deg > widest)
                        throw new IllegalArgumentException(je.getKey() + ": twist_cap.deg " + deg + " must be above 0 and at most "
                                + widest + " (the widest twist axis)");
                    twistCap = new TwistCap(c.get("hinge").getAsString(), deg);
                }
                joints.put(je.getKey(), new Joint(je.getKey(), kind, hingePx, Collections.unmodifiableMap(parts),
                        List.copyOf(axes), spread, seam, twistHinge, twistCap));
            }
            for (Joint jt : joints.values()) {
                if (jt.twistHinge() == null) continue;
                Joint target = joints.get(jt.twistHinge());
                if (target == null || !"hinge".equals(target.kind()))
                    throw new IllegalArgumentException(jt.id() + ": twist_hinge " + jt.twistHinge() + " is not a hinge joint");
            }
            for (Joint jt : joints.values()) {
                TwistCap cap = jt.twistCap();
                if (cap == null) continue;
                Joint target = joints.get(cap.hinge());
                if (target == null || !"hinge".equals(target.kind()))
                    throw new IllegalArgumentException(jt.id() + ": twist_cap.hinge " + cap.hinge() + " is not a hinge joint");
                if (cap.hinge().equals(jt.twistHinge()))
                    throw new IllegalArgumentException(jt.id() + ": twist_cap.hinge equals twist_hinge");
                for (List<String> names : jt.parts().values()) {
                    if (names.isEmpty()) continue;
                    List<String> chain = chains.get(names.get(0));
                    if (chain == null || !chain.contains(cap.hinge()))
                        throw new IllegalArgumentException(jt.id() + ": twist_cap.hinge " + cap.hinge() + " is not in the chain of "
                                + names.get(0));
                }
            }
            RigJoints out = new RigJoints(version, Collections.unmodifiableMap(joints), Collections.unmodifiableMap(chains),
                    Collections.unmodifiableMap(overlay), mirrorFlip, parseRules(root));
            out.parseSmooth(root, source);
            out.parseLimbTaper(root);
            return out;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(source + ": " + e.getMessage(), e);
        }
    }

    /** Kind {@code root} carries root channels only and no parts; root channels are refused on every other kind. */
    private static void checkRootKind(String id, String kind, List<Axis> axes, Map<String, List<String>> parts) {
        boolean root = "root".equals(kind);
        if (root) {
            for (List<String> names : parts.values())
                if (!names.isEmpty()) throw new IllegalArgumentException(id + ": a root joint moves no model part");
        }
        for (Axis a : axes) {
            if (root != a.channel().isRoot())
                throw new IllegalArgumentException(id + ": axis " + a.id() + " uses channel " + a.channel().id
                        + (root ? ", which a root joint may not (root channels only)" : ", a root channel on a " + kind + " joint"));
        }
    }

    /**
     * 0.8.11 (lq-310): the {@code limb_taper} block. Refuses (IllegalArgumentException, as the joints block does) a limb
     * part with no chain, girth keys that are not exactly root + every hinge of the chain + end, a ratio outside (0, 1.5],
     * a {@code [near, far]} pair on a hinge that is not a seam, {@code slight} outside [0, 1]. No block: no taper.
     */
    private void parseLimbTaper(JsonObject root) {
        if (!root.has("limb_taper")) return;
        JsonObject lt = root.getAsJsonObject("limb_taper");
        float s;
        if (lt.has("slight")) {
            JsonElement f = lt.get("slight");
            if (!f.isJsonPrimitive() || !f.getAsJsonPrimitive().isNumber())
                throw new IllegalArgumentException("limb_taper.slight must be a number");
            s = f.getAsFloat();
            if (!(s >= 0F && s <= 1F)) throw new IllegalArgumentException("limb_taper.slight " + s + " must be in [0, 1]");
        } else {
            throw new IllegalArgumentException("limb_taper.slight is missing");
        }
        Map<String, LimbTaper.Limb> out = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        if (!lt.has("limbs") || !lt.get("limbs").isJsonObject()) throw new IllegalArgumentException("limb_taper.limbs is missing");
        {
            for (var e : lt.getAsJsonObject("limbs").entrySet()) {
                String id = "limb_taper.limbs." + e.getKey();
                JsonObject l = e.getValue().getAsJsonObject();
                List<String> parts = new ArrayList<>();
                if (!l.has("parts") || !l.get("parts").isJsonArray() || l.getAsJsonArray("parts").isEmpty())
                    throw new IllegalArgumentException(id + ": parts must list the limb's base parts");
                for (JsonElement p : l.getAsJsonArray("parts")) parts.add(p.getAsString());
                List<String> chain = null;
                for (String p : parts) {
                    List<String> c = chains.get(p);
                    if (c == null || c.isEmpty()) throw new IllegalArgumentException(id + ": part " + p + " has no chain");
                    if (chain != null && !chain.equals(c)) throw new IllegalArgumentException(id + ": parts have different chains");
                    chain = c;
                    if (!seen.add(p)) throw new IllegalArgumentException(id + ": part " + p + " is in two limbs");
                }
                if (!l.has("girth") || !l.get("girth").isJsonObject()) throw new IllegalArgumentException(id + ": girth is missing");
                JsonObject g = l.getAsJsonObject("girth");
                List<String> keys = new ArrayList<>();
                keys.add("root");
                keys.addAll(chain);
                keys.add("end");
                if (!g.keySet().equals(new HashSet<>(keys)) || g.size() != keys.size())
                    throw new IllegalArgumentException(id + ": girth keys must be exactly " + keys + ", not " + g.keySet());
                Map<String, float[]> girth = new LinkedHashMap<>();
                for (String k : keys) {
                    JsonElement v = g.get(k);
                    float[] r;
                    if (v.isJsonArray()) {
                        Joint hj = joints.get(k);
                        if (hj == null || !hj.seam())
                            throw new IllegalArgumentException(id + ": girth." + k + " is a [near, far] pair but " + k + " is not a seam");
                        JsonArray a = v.getAsJsonArray();
                        if (a.size() != 2) throw new IllegalArgumentException(id + ": girth." + k + " needs [near, far]");
                        r = new float[] {ratio(id, k, a.get(0)), ratio(id, k, a.get(1))};
                    } else {
                        float x = ratio(id, k, v);
                        r = new float[] {x, x};
                    }
                    girth.put(k, r);
                }
                out.put(e.getKey(), new LimbTaper.Limb(List.copyOf(parts), List.copyOf(chain), girth));
            }
        }
        limbTaper = new LimbTaper(s, Collections.unmodifiableMap(out));
    }

    private static float ratio(String id, String key, JsonElement v) {
        if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException(id + ": girth." + key + " must be a number");
        float r = v.getAsFloat();
        if (!(r > 0F && r <= 1.5F)) throw new IllegalArgumentException(id + ": girth." + key + " " + r + " must be in (0, 1.5]");
        return r;
    }

    /** Smooth joints blocks: each block is read alone; a bad value logs one WARN and that block is treated as absent. */
    private void parseSmooth(JsonObject root, String source) {
        List<String> warn = new ArrayList<>();
        try {
            if (root.has("zones")) {
                Map<String, Zone> m = new LinkedHashMap<>();
                for (var e : root.getAsJsonObject("zones").entrySet()) {
                    // hand-grip-axis: a seam joint may have a zone; the zone blends it (it keeps its turn order, the part is not cut)
                    m.put(e.getKey(), parseZone(e.getValue().getAsJsonObject()));
                }
                zones = Collections.unmodifiableMap(m);
            }
        } catch (RuntimeException e) {
            warn(warn, source, "zones", e);
        }
        try {
            if (root.has("seats")) {
                Map<String, Seat> m = new LinkedHashMap<>();
                SeatPlayers players = null;
                for (var e : root.getAsJsonObject("seats").entrySet()) {
                    if ("players".equals(e.getKey())) players = parsePlayers(e.getValue().getAsJsonObject());
                    else m.put(e.getKey(), parseSeat(e.getValue().getAsJsonObject()));
                }
                seats = Collections.unmodifiableMap(m);
                seatPlayers = players;
            }
        } catch (RuntimeException e) {
            seats = Map.of();
            seatPlayers = null;
            warn(warn, source, "seats", e);
        }
        try {
            if (root.has("zone_lod")) zoneLod = parseLod(root.getAsJsonObject("zone_lod"));
        } catch (RuntimeException e) {
            warn(warn, source, "zone_lod", e);
        }
        warnings = List.copyOf(warn);
    }

    private static void warn(List<String> warn, String source, String block, RuntimeException e) {
        String line = source + ": " + block + " ignored: " + e.getMessage();
        warn.add(line);
        LOGGER.warn("[castlelib rig] {}", line);
    }

    private static Zone parseZone(JsonObject o) {
        float[] zp = zonePx(o);
        int steps = steps(o);
        float bulge = o.has("bulge") ? number(o, "bulge", 0, Float.MAX_VALUE) : 0F;
        float share = o.has("twist_share") ? number(o, "twist_share", 0, 1) : Float.NaN;
        List<Float> extra = new ArrayList<>();
        if (o.has("extra_rings_px")) for (JsonElement e : o.getAsJsonArray("extra_rings_px")) extra.add(finite(e, "extra_rings_px"));
        List<Float> weights = new ArrayList<>();
        if (o.has("weights")) {
            for (JsonElement e : o.getAsJsonArray("weights")) {
                float w = finite(e, "weights");
                if (w <= 0) throw new IllegalArgumentException("weights must be positive");
                weights.add(w);
            }
            if (weights.size() != steps) throw new IllegalArgumentException("weights needs " + steps + " numbers");
        }
        float[] span = span(o);
        return new Zone(zp[0], zp[1], steps, bulge, share, List.copyOf(extra), List.copyOf(weights), span[0], span[1]);
    }

    private static Seat parseSeat(JsonObject o) {
        float[] zp = zonePx(o);
        int steps = steps(o);
        float[] absorb = pair(o, "absorb_deg");
        if (!(0 < absorb[0] && absorb[0] < absorb[1])) throw new IllegalArgumentException("absorb_deg must rise from above 0");
        float[] dead = pair(o, "dead_band_deg");
        if (!(0 <= dead[0] && dead[0] < dead[1] && dead[1] <= 90)) throw new IllegalArgumentException("dead_band_deg must rise inside 0..90");
        float snap = finite(o.get("snap_deg"), "snap_deg");
        if (snap <= 0) throw new IllegalArgumentException("snap_deg must be above 0");
        float[] span = span(o);
        boolean fp = false;
        if (o.has("first_person")) {
            JsonElement f = o.get("first_person");
            if (!f.isJsonPrimitive() || !f.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("first_person must be true or false");
            fp = f.getAsBoolean();
        }
        return new Seat(zp[0], zp[1], steps, absorb[0], absorb[1], dead[0], dead[1], snap, span[0], span[1], fp);
    }

    private static SeatPlayers parsePlayers(JsonObject o) {
        float within = o.has("within_blocks") ? number(o, "within_blocks", 0, Float.MAX_VALUE) : DEFAULT_WITHIN;
        if (within <= 0) throw new IllegalArgumentException("within_blocks must be above 0");
        int nearest = DEFAULT_NEAREST;
        if (o.has("nearest")) {
            float n = number(o, "nearest", 1, Integer.MAX_VALUE);
            if (n != Math.rint(n)) throw new IllegalArgumentException("nearest must be a whole number");
            nearest = (int) n;
        }
        float fade = o.has("fade_blocks") ? number(o, "fade_blocks", 0, Float.MAX_VALUE) : DEFAULT_FADE;
        if (fade > within) throw new IllegalArgumentException("fade_blocks is more than within_blocks");
        return new SeatPlayers(within, nearest, fade);
    }

    private static ZoneLod parseLod(JsonObject o) {
        float within = o.has("smooth_within_blocks") ? number(o, "smooth_within_blocks", 0, Float.MAX_VALUE) : DEFAULT_WITHIN;
        float hyst = o.has("hysteresis_blocks") ? number(o, "hysteresis_blocks", 0, Float.MAX_VALUE) : DEFAULT_HYSTERESIS;
        return new ZoneLod(within, hyst);
    }

    private static float[] zonePx(JsonObject o) {
        JsonElement z = o.get("zone_px");
        if (z == null) throw new IllegalArgumentException("zone_px missing");
        if (z.isJsonArray()) {
            JsonArray a = z.getAsJsonArray();
            if (a.size() != 2) throw new IllegalArgumentException("zone_px must be a number or [root, far]");
            float r = finite(a.get(0), "zone_px"), f = finite(a.get(1), "zone_px");
            if (r < 0 || f < 0) throw new IllegalArgumentException("zone_px must not be negative");
            return new float[]{r, f};
        }
        float v = finite(z, "zone_px");
        if (v < 0) throw new IllegalArgumentException("zone_px must not be negative");
        return new float[]{v, v};
    }

    private static int steps(JsonObject o) {
        float s = number(o, "steps", 1, 6);
        if (s != Math.rint(s)) throw new IllegalArgumentException("steps must be a whole number 1..6");
        return (int) s;
    }

    /** {@code twist_span_px} as [from, to], or [NaN, NaN] when absent. */
    private static float[] span(JsonObject o) {
        if (!o.has("twist_span_px")) return new float[]{Float.NaN, Float.NaN};
        float[] s = pair(o, "twist_span_px");
        if (!(s[0] < s[1])) throw new IllegalArgumentException("twist_span_px must rise");
        return s;
    }

    private static float[] pair(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() != 2) throw new IllegalArgumentException(key + " must be [a, b]");
        JsonArray a = e.getAsJsonArray();
        return new float[]{finite(a.get(0), key), finite(a.get(1), key)};
    }

    private static float number(JsonObject o, String key, float min, float max) {
        float v = finite(o.get(key), key);
        if (v < min || v > max) throw new IllegalArgumentException(key + " " + v + " outside " + min + ".." + max);
        return v;
    }

    private static float finite(JsonElement e, String key) {
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException(key + " must be a number");
        float f = e.getAsFloat();
        if (Float.isNaN(f) || Float.isInfinite(f)) throw new IllegalArgumentException(key + " not finite");
        return f;
    }

    private static List<Rule> parseRules(JsonObject root) {
        List<Rule> out = new ArrayList<>();
        if (!root.has("rules")) return List.copyOf(out);
        for (JsonElement re : root.getAsJsonArray("rules")) {
            JsonObject r = re.getAsJsonObject();
            String type = r.get("type").getAsString();
            String id = r.get("id").getAsString();
            if ("ellipse".equals(type)) {
                out.add(new Rule(id, type, r.get("joint").getAsString(), strings(r.getAsJsonArray("axes")), null, null, null,
                        Double.NaN, null, null, Double.NaN, Double.NaN, false));
            } else if ("coupled_limit".equals(type)) {
                JsonObject w = r.getAsJsonObject("when"), t = r.getAsJsonObject("then"), e = r.getAsJsonObject("else");
                out.add(new Rule(id, type, null, List.of(), w.get("joint").getAsString(), w.get("axis").getAsString(),
                        w.get("op").getAsString(), w.get("value").getAsDouble(), t.get("joint").getAsString(),
                        t.get("axis").getAsString(), t.get("max").getAsDouble(), e.get("max").getAsDouble(),
                        !r.has("same_side") || r.get("same_side").getAsBoolean()));
            }
        }
        return List.copyOf(out);
    }

    private static Spread parseSpread(JsonObject s) {
        List<Float> hinges = floats(s, "hinges");
        List<Float> twist = floats(s, "twist"), bx = floats(s, "bend_x"), bz = floats(s, "bend_z");
        if (!s.has("zones") || !s.get("zones").isJsonArray()) throw new IllegalArgumentException("spread: zones (array) missing");
        List<String> zones = strings(s.getAsJsonArray("zones"));
        int n = hinges.size();
        if (n < 1 || n > 6 || zones.size() != n || twist.size() != n || bx.size() != n || bz.size() != n)
            throw new IllegalArgumentException("spread: hinges, zones, twist, bend_x and bend_z need the same length (1..6)");
        for (List<Float> l : List.of(twist, bx, bz)) {
            float sum = 0F;
            for (float v : l) sum += v;
            if (Math.abs(sum - 1F) > 1.0E-4F) throw new IllegalArgumentException("spread shares must sum to 1, not " + sum);
        }
        return new Spread(hinges, zones, twist, bx, bz);
    }

    private static List<Float> floats(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonArray()) throw new IllegalArgumentException(key + " must be a list of numbers");
        List<Float> out = new ArrayList<>();
        for (JsonElement x : e.getAsJsonArray()) out.add(finite(x, key));
        return List.copyOf(out);
    }

    private static List<String> strings(JsonArray a) {
        List<String> out = new ArrayList<>(a.size());
        for (JsonElement e : a) out.add(e.getAsString());
        return List.copyOf(out);
    }
}
