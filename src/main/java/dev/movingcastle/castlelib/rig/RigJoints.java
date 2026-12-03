package dev.movingcastle.castlelib.rig;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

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
        BEND_X("bend_x", true), BEND_Z("bend_z", true), TWIST("twist", true);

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
                       boolean mirrorFlip) {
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
     * One joint. {@code parts}: side ({@code right}, {@code left} or {@code center}) to the part names it moves, base part
     * first, overlays after. {@code hingePx} is NaN for joints that are not hinges.
     */
    public record Joint(String id, String kind, float hingePx, Map<String, List<String>> parts, List<Axis> axes) {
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

    private final int version;
    private final List<Rule> rules;
    private final Map<String, Joint> joints;
    private final Map<String, List<String>> chains;
    private final Map<String, String> overlayOf;
    private final Set<Channel> mirrorFlip;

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
     * (RigMath applies a hinge's twist to everything beyond it). -1 if the part has no such hinge.
     */
    public int hingeIndex(String part, String jointId) {
        List<String> chain = chains.get(part);
        if (chain == null || chain.isEmpty()) return -1;
        int i = chain.indexOf(jointId);
        if (i >= 0) return i;
        Joint j = joints.get(jointId);
        return j != null && "twist".equals(j.kind) ? 0 : -1;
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
                            flip.contains(ch)));
                }
                joints.put(je.getKey(), new Joint(je.getKey(), kind, hingePx, Collections.unmodifiableMap(parts),
                        List.copyOf(axes)));
            }
            return new RigJoints(version, Collections.unmodifiableMap(joints), Collections.unmodifiableMap(chains),
                    Collections.unmodifiableMap(overlay), mirrorFlip, parseRules(root));
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(source + ": " + e.getMessage(), e);
        }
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

    private static List<String> strings(JsonArray a) {
        List<String> out = new ArrayList<>(a.size());
        for (JsonElement e : a) out.add(e.getAsString());
        return List.copyOf(out);
    }
}
