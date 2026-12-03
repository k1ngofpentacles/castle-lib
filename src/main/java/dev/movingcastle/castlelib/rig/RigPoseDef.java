package dev.movingcastle.castlelib.rig;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Rig P4a: a named player pose, pure (Gson only, no Minecraft classes). A pose is a list of channel rows
 * {@code {joint, axis, side, deg}} plus a {@link Mode} and a {@link View}. Sides are {@code right}, {@code left},
 * {@code both}, {@code center} (or absent) as {@code RigPoseMath}, plus {@code main} and {@code off}, which
 * {@link #resolveSide} turns into right or left from the entity's main arm at apply time.
 *
 * <p>Data form, one pose per file {@code assets/<ns>/rig/poses/<path>.json} (id {@code <ns>:<path>}):
 * <pre>{@code
 * {"mode": "set", "view": "both",
 *  "channels": [{"joint": "shoulder", "axis": "flexion", "side": "main", "deg": 110},
 *               {"joint": "elbow", "axis": "flexion", "side": "main", "deg": 40}]}
 * }</pre>
 * Parsing is lenient per row: an unknown joint, axis or side drops that row with one WARN naming the source and the row;
 * a file with no usable row is refused ({@link #parse} returns null) with one WARN.
 */
public final class RigPoseDef {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    public static final String MAIN = "main";
    public static final String OFF = "off";
    public static final String BOTH = "both";
    private static final Set<String> SIDES = Set.of(RigJoints.RIGHT, RigJoints.LEFT, BOTH, RigJoints.CENTER, MAIN, OFF);

    /** {@code SET}: blend toward the degrees; {@code ADD}: add weight x degrees. */
    public enum Mode {
        SET, ADD;

        static Mode of(String s) {
            return switch (s.toLowerCase(Locale.ROOT)) {
                case "set" -> SET;
                case "add" -> ADD;
                default -> throw new IllegalArgumentException("mode " + s);
            };
        }
    }

    /** Which pass the pose shows in. */
    public enum View {
        BOTH, THIRD, FIRST;

        static View of(String s) {
            return switch (s.toLowerCase(Locale.ROOT)) {
                case "both" -> BOTH;
                case "third" -> THIRD;
                case "first" -> FIRST;
                default -> throw new IllegalArgumentException("view " + s);
            };
        }

        /** True when the pose shows in the pass ({@code firstPerson} = the first-person hand pass). */
        public boolean shows(boolean firstPerson) {
            return this == BOTH || (this == FIRST) == firstPerson;
        }
    }

    /** One channel row; {@code side} is one of the {@link #SIDES} (never null). */
    public record Row(String joint, String axis, String side, double deg) {
    }

    private final Mode mode;
    private final View view;
    private final List<Row> rows;
    private final double bodyYaw;
    private final boolean itemAim;
    private final boolean mirrorYaw;
    private final String freeFoot;

    private RigPoseDef(Mode mode, View view, List<Row> rows, double bodyYaw, boolean itemAim, boolean mirrorYaw, String freeFoot) {
        this.mode = mode;
        this.view = view;
        this.rows = List.copyOf(rows);
        this.bodyYaw = bodyYaw;
        this.itemAim = itemAim;
        this.mirrorYaw = mirrorYaw;
        this.freeFoot = freeFoot;
    }

    /**
     * Rig review finding 1: the leg a stride swings through the air ("free_foot": "main" | "off"), left out of the ground
     * contact; null when the pose names none. Resolve with {@link #resolveSide} (main/off follow the entity's main arm).
     */
    public String freeFoot() {
        return freeFoot;
    }

    /**
     * Rig lq-197 part 2: the turn of the whole body about the feet (degrees, third person), as vanilla's body rotation
     * adds to {@code yBodyRot}: negative turns toward the entity's left. For a left-handed entity ({@code leftHanded})
     * the sign flips when the pose is {@link #mirrorYaw()}. 0 when the pose has no {@code "body"}.
     */
    public double bodyYaw(boolean leftHanded) {
        return mirrorYaw && leftHanded ? -bodyYaw : bodyYaw;
    }

    /** True when the pose asks that the held item in the main arm lie along the look ({@code "item": {"aim": true}}). */
    public boolean itemAim() {
        return itemAim;
    }

    /** True when unsided yaw rows (centre side, axis {@code rotation_*}: neck, waist) and the body yaw flip for a left-handed entity. */
    public boolean mirrorYaw() {
        return mirrorYaw;
    }

    /** The degrees of {@code row} for an entity: unsided rotation rows flip sign for a left-handed one when {@link #mirrorYaw()}. */
    public double degFor(Row row, boolean leftHanded) {
        if (mirrorYaw && leftHanded && RigJoints.CENTER.equals(row.side()) && row.axis().startsWith("rotation")) return -row.deg();
        return row.deg();
    }

    public Mode mode() {
        return mode;
    }

    public View view() {
        return view;
    }

    public List<Row> rows() {
        return rows;
    }

    /**
     * {@code main} / {@code off} to right / left for an entity ({@code leftHanded}: its main arm is the left); other sides
     * are returned as they are. A null or empty side is {@code center}.
     */
    public static String resolveSide(String side, boolean leftHanded) {
        if (side == null || side.isEmpty()) return RigJoints.CENTER;
        if (MAIN.equals(side)) return leftHanded ? RigJoints.LEFT : RigJoints.RIGHT;
        if (OFF.equals(side)) return leftHanded ? RigJoints.RIGHT : RigJoints.LEFT;
        return side;
    }

    /** Why a row cannot be used with this table, or null when it can. */
    static String problem(RigJoints joints, String joint, String axis, String side) {
        RigJoints.Joint j = joints.joint(joint);
        if (j == null) return "unknown joint " + joint;
        if (j.axis(axis) == null) return "joint " + joint + " has no axis " + axis;
        if (!SIDES.contains(side)) return "unknown side " + side;
        boolean sidedUse = !RigJoints.CENTER.equals(side);
        if (sidedUse && !j.sided()) return "joint " + joint + " has no side " + side;
        if (!sidedUse && j.sided()) return "joint " + joint + " needs a side";
        return null;
    }

    private static String normalSide(String side) {
        return side == null || side.isEmpty() ? RigJoints.CENTER : side.toLowerCase(Locale.ROOT);
    }

    /**
     * Parses a pose file. Returns null (one WARN) when the file is not an object or has no usable row; bad rows are
     * dropped with one WARN each.
     */
    public static RigPoseDef parse(JsonElement root, RigJoints joints, String source) {
        try {
            if (root == null || !root.isJsonObject()) throw new IllegalArgumentException("not a JSON object");
            JsonObject o = root.getAsJsonObject();
            Mode mode = o.has("mode") ? Mode.of(o.get("mode").getAsString()) : Mode.SET;
            View view = o.has("view") ? View.of(o.get("view").getAsString()) : View.BOTH;
            if (!o.has("channels") || !o.get("channels").isJsonArray()) throw new IllegalArgumentException("no channels list");
            JsonArray arr = o.getAsJsonArray("channels");
            List<Row> rows = new ArrayList<>();
            for (int i = 0; i < arr.size(); i++) {
                try {
                    JsonObject r = arr.get(i).getAsJsonObject();
                    String joint = r.get("joint").getAsString();
                    String axis = r.get("axis").getAsString();
                    String side = normalSide(r.has("side") ? r.get("side").getAsString() : null);
                    double deg = r.get("deg").getAsDouble();
                    String why = Double.isNaN(deg) || Double.isInfinite(deg) ? "deg is not finite" : problem(joints, joint, axis, side);
                    if (why != null) {
                        LOGGER.warn("[castlelib] rig pose {}: row {} dropped ({})", source, i, why);
                        continue;
                    }
                    rows.add(new Row(joint, axis, side, deg));
                } catch (RuntimeException e) {
                    LOGGER.warn("[castlelib] rig pose {}: row {} dropped ({})", source, i, e.toString());
                }
            }
            if (rows.isEmpty()) throw new IllegalArgumentException("no usable channel row");
            double yaw = 0;
            if (o.has("body") && o.get("body").isJsonObject() && o.getAsJsonObject("body").has("yaw")) {
                yaw = o.getAsJsonObject("body").get("yaw").getAsDouble();
                if (Double.isNaN(yaw) || Double.isInfinite(yaw)) throw new IllegalArgumentException("body yaw is not finite");
            }
            boolean aim = o.has("item") && o.get("item").isJsonObject() && o.getAsJsonObject("item").has("aim")
                    && o.getAsJsonObject("item").get("aim").getAsBoolean();
            boolean mirror = o.has("mirror_yaw") && o.get("mirror_yaw").getAsBoolean();
            String free = null;
            if (o.has("free_foot")) {
                free = o.get("free_foot").getAsString();
                if (!MAIN.equals(free) && !OFF.equals(free)) throw new IllegalArgumentException("free_foot " + free);
            }
            return new RigPoseDef(mode, view, rows, yaw, aim, mirror, free);
        } catch (RuntimeException e) {
            LOGGER.warn("[castlelib] rig pose {} refused ({})", source, e.toString());
            return null;
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Code form. {@link #build()} validates every row against the bundled joint table and throws on a bad one. */
    public static final class Builder {
        private Mode mode = Mode.SET;
        private View view = View.BOTH;
        private final List<Row> rows = new ArrayList<>();

        private Builder() {
        }

        public Builder mode(Mode mode) {
            this.mode = mode;
            return this;
        }

        public Builder view(View view) {
            this.view = view;
            return this;
        }

        /** Adds a row; {@code side} may be null for neck and waist. */
        public Builder channel(String joint, String axis, String side, double deg) {
            rows.add(new Row(joint, axis, normalSide(side), deg));
            return this;
        }

        public RigPoseDef build() {
            if (rows.isEmpty()) throw new IllegalArgumentException("a pose needs at least one channel");
            RigJoints joints = RigJoints.loadBundled();
            for (Row r : rows) {
                String why = Double.isNaN(r.deg) || Double.isInfinite(r.deg) ? "deg is not finite" : problem(joints, r.joint, r.axis, r.side);
                if (why != null) throw new IllegalArgumentException("pose row " + r + ": " + why);
            }
            return new RigPoseDef(mode, view, rows, 0, false, false, null);
        }
    }
}
