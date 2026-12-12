package dev.movingcastle.castlelib.rig.anim;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The held poses' head keys (combat slice; PROVISIONAL(head-keys-v3)): per weapon and held pose a few key sets (helmet, standing or moving), each a grid
 * over (look yaw against the body, look pitch) of the weapon arm's eight rows, read from {@code assets/castlelib/rig/slice_keys/head_keys.json}
 * (written by tools/rig/gen_combat_slice_head_keys.py from docs/design/combat-slice-head-keys.json) and blended by the look. Pure, common.
 *
 * <p>The blend (canon motions 3.1): bilinear inside a cell, clamped outside the grid; every hinge row is lerped, the shoulder's three axes (flexion,
 * abduction, internal rotation) are slerped as one quaternion in the draw's order ({@link #quat}). Yaw is + toward the weapon side, pitch + down; a left-handed
 * player's yaw is mirrored by the caller.
 */
public final class HeadKeys {
    public static final int FORMAT = 1;
    /** The eight rows of a key, in file order; {@code joint.axis} of the weapon (main) side. The first three are the shoulder. */
    public static final String[] ROWS = {"shoulder.flexion", "shoulder.abduction", "shoulder.internal_rotation", "elbow.flexion", "forearm.pronation",
            "wrist.flexion", "wrist.radial_deviation", "hand.grip"};
    public static final int N = ROWS.length;

    /** One key set: the grid axes (degrees, strictly rising) and {@code keys[yaw][pitch][row]} (degrees). */
    public static final class KeySet {
        public final float[] yaw, pitch;
        public final float[][][] keys;
        public final boolean[][] stored;

        KeySet(float[] yaw, float[] pitch, float[][][] keys, boolean[][] stored) {
            this.yaw = yaw;
            this.pitch = pitch;
            this.keys = keys;
            this.stored = stored;
        }

        public int keyCount() {
            return yaw.length * pitch.length;
        }
    }

    /** The ticks the look spring needs to halve its error (DATA, PROVISIONAL(look-spring-half-life)). */
    public final double lookSpringHalfLifeTicks;
    private final Map<String, Map<String, KeySet>> poses;

    private HeadKeys(double halfLife, Map<String, Map<String, KeySet>> poses) {
        this.lookSpringHalfLifeTicks = halfLife;
        this.poses = poses;
    }

    /** Strict: any missing field, wrong shape or non-finite number throws {@link IllegalArgumentException}. */
    public static HeadKeys parse(JsonObject o) {
        if (o.get("format") == null || o.get("format").getAsInt() != FORMAT) throw new IllegalArgumentException("head keys: format " + FORMAT + " expected");
        double half = o.get("look_spring_half_life_ticks").getAsDouble();
        if (!(half > 0) || Double.isInfinite(half)) throw new IllegalArgumentException("head keys: look_spring_half_life_ticks must be > 0");
        JsonArray rows = o.getAsJsonArray("rows");
        if (rows.size() != N) throw new IllegalArgumentException("head keys: " + N + " rows expected");
        for (int i = 0; i < N; i++) {
            if (!ROWS[i].equals(rows.get(i).getAsString())) throw new IllegalArgumentException("head keys: row " + i + " must be " + ROWS[i]);
        }
        Map<String, Map<String, KeySet>> poses = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> pe : o.getAsJsonObject("poses").entrySet()) {
            Map<String, KeySet> sets = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> se : pe.getValue().getAsJsonObject().entrySet()) {
                sets.put(se.getKey(), keySet(pe.getKey() + "/" + se.getKey(), se.getValue().getAsJsonObject()));
            }
            if (sets.isEmpty()) throw new IllegalArgumentException("head keys: pose " + pe.getKey() + " has no set");
            poses.put(pe.getKey(), sets);
        }
        if (poses.isEmpty()) throw new IllegalArgumentException("head keys: no pose");
        return new HeadKeys(half, poses);
    }

    private static float[] axis(String where, JsonArray a) {
        if (a.size() < 2) throw new IllegalArgumentException("head keys " + where + ": an axis needs two values or more");
        float[] out = new float[a.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = a.get(i).getAsFloat();
            if (Float.isNaN(out[i]) || Float.isInfinite(out[i]) || (i > 0 && !(out[i] > out[i - 1]))) {
                throw new IllegalArgumentException("head keys " + where + ": an axis must rise strictly");
            }
        }
        return out;
    }

    private static KeySet keySet(String where, JsonObject s) {
        float[] yaw = axis(where, s.getAsJsonArray("yaw")), pitch = axis(where, s.getAsJsonArray("pitch"));
        JsonArray k = s.getAsJsonArray("keys"), st = s.getAsJsonArray("stored");
        if (k.size() != yaw.length || st.size() != yaw.length) throw new IllegalArgumentException("head keys " + where + ": " + yaw.length + " yaw columns expected");
        float[][][] keys = new float[yaw.length][pitch.length][N];
        boolean[][] stored = new boolean[yaw.length][pitch.length];
        for (int i = 0; i < yaw.length; i++) {
            JsonArray col = k.get(i).getAsJsonArray(), scol = st.get(i).getAsJsonArray();
            if (col.size() != pitch.length || scol.size() != pitch.length) throw new IllegalArgumentException("head keys " + where + ": " + pitch.length + " pitch rows expected");
            for (int j = 0; j < pitch.length; j++) {
                JsonArray v = col.get(j).getAsJsonArray();
                if (v.size() != N) throw new IllegalArgumentException("head keys " + where + ": a key needs " + N + " values");
                for (int r = 0; r < N; r++) {
                    keys[i][j][r] = v.get(r).getAsFloat();
                    if (Float.isNaN(keys[i][j][r]) || Float.isInfinite(keys[i][j][r])) throw new IllegalArgumentException("head keys " + where + ": a value is not finite");
                }
                stored[i][j] = scol.get(j).getAsBoolean();
            }
        }
        return new KeySet(yaw, pitch, keys, stored);
    }

    /** The set {@code set} of pose {@code pose} ({@code sword_high}, {@code mace_carry}, ...), or null. */
    @Nullable
    public KeySet set(String pose, String set) {
        Map<String, KeySet> m = poses.get(pose);
        return m == null ? null : m.get(set);
    }

    public boolean hasPose(String pose) {
        return poses.containsKey(pose);
    }

    /** Pose names, in file order. */
    public java.util.Set<String> poseNames() {
        return poses.keySet();
    }

    public java.util.Set<String> setNames(String pose) {
        Map<String, KeySet> m = poses.get(pose);
        return m == null ? java.util.Set.of() : m.keySet();
    }

    /** Total keys over every pose and set. */
    public int keyCount() {
        int n = 0;
        for (Map<String, KeySet> m : poses.values()) for (KeySet s : m.values()) n += s.keyCount();
        return n;
    }

    // ---- the blend ----

    /** The row index of {@code joint.axis} (the weapon side), or -1. */
    public static int rowOf(String joint, String axis) {
        String name = joint + "." + axis;
        for (int i = 0; i < N; i++) if (ROWS[i].equals(name)) return i;
        return -1;
    }

    /** The clip channel name of row {@code i} as {@link SliceSet} writes it: {@code joint|axis|main}. */
    public static String channelOf(int i) {
        String r = ROWS[i];
        int dot = r.indexOf('.');
        return r.substring(0, dot) + "|" + r.substring(dot + 1) + "|main";
    }

    /** Scratch for {@link #blend}: one per caller (client thread, or a test); no allocation per call. */
    public static final class Blender {
        private final double[] qa = new double[4], qb = new double[4], qc = new double[4], qd = new double[4], qe = new double[4], qf = new double[4];

        /**
         * The eight rows at (yaw, pitch) degrees: clamped to the grid, bilinear inside a cell, the shoulder slerped. Exactly a stored key at its grid
         * point. {@code out} has {@link #N} slots.
         */
        public void blend(KeySet s, double yaw, double pitch, float[] out) {
            double y = Math.max(s.yaw[0], Math.min(s.yaw[s.yaw.length - 1], yaw));
            double p = Math.max(s.pitch[0], Math.min(s.pitch[s.pitch.length - 1], pitch));
            int i = cell(s.yaw, y), j = cell(s.pitch, p);
            double fx = (y - s.yaw[i]) / (s.yaw[i + 1] - s.yaw[i]), fy = (p - s.pitch[j]) / (s.pitch[j + 1] - s.pitch[j]);
            float[] a = s.keys[i][j], b = s.keys[i + 1][j], c = s.keys[i][j + 1], d = s.keys[i + 1][j + 1];
            if ((fx == 0 || fx == 1) && (fy == 0 || fy == 1)) { // a grid point: the key itself
                System.arraycopy(fx == 0 ? (fy == 0 ? a : c) : (fy == 0 ? b : d), 0, out, 0, N);
                return;
            }
            for (int r = 3; r < N; r++) {
                double lo = a[r] + (b[r] - a[r]) * fx, hi = c[r] + (d[r] - c[r]) * fx;
                out[r] = (float) (lo + (hi - lo) * fy);
            }
            quat(a, qa);
            quat(b, qb);
            quat(c, qc);
            quat(d, qd);
            slerp(qa, qb, fx, qe);
            slerp(qc, qd, fx, qf);
            slerp(qe, qf, fy, qa);
            euler(qa, out);
        }
    }

    /** The shoulder rows of {@code key} through the quaternion and back (test hook: the round trip must return them). */
    public static void shoulderRoundTrip(float[] key, float[] out) {
        double[] q = new double[4];
        quat(key, q);
        euler(q, out);
    }

    /** The look yaw as the key grid reads it: + toward the weapon side, so a left-handed player's is mirrored. */
    public static double gridYaw(double lookYaw, boolean leftHanded) {
        return leftHanded ? -lookYaw : lookYaw;
    }

    /** Index {@code i} with {@code axis[i] <= v <= axis[i + 1]} (the last cell for the top end). */
    static int cell(float[] axis, double v) {
        int i = 0;
        while (i < axis.length - 2 && v >= axis[i + 1]) i++;
        return i;
    }

    // ---- the shoulder as a quaternion (w, x, y, z) ----

    /**
     * The rotation the draw gives the arm part for the key's first three rows (degrees): vanilla's {@code ModelPart.translateAndRotate} applies
     * {@code rotationZYX(zRot, yRot, xRot)}, so {@code R = Rz(zRot) Ry(yRot) Rx(xRot)}, with the channels the joint table gives the right arm
     * (joints.json shoulder: flexion = xRot sign -1, abduction = zRot sign +1, internal_rotation = yRot sign -1).
     */
    static void quat(float[] k, double[] q) {
        double x = -Math.toRadians(k[0]) / 2, z = Math.toRadians(k[1]) / 2, y = -Math.toRadians(k[2]) / 2;
        double cx = Math.cos(x), sx = Math.sin(x), cy = Math.cos(y), sy = Math.sin(y), cz = Math.cos(z), sz = Math.sin(z);
        double w1 = cz * cy, x1 = -sz * sy, y1 = cz * sy, z1 = sz * cy; // qz * qy
        q[0] = w1 * cx - x1 * sx;
        q[1] = w1 * sx + x1 * cx;
        q[2] = y1 * cx + z1 * sx;
        q[3] = -y1 * sx + z1 * cx;
    }

    /** The first three rows (degrees) of the rotation {@code q}, the inverse of {@link #quat} (the ZYX Euler angles, then the joint table's signs). */
    static void euler(double[] q, float[] out) {
        double w = q[0], x = q[1], y = q[2], z = q[3];
        double r20 = 2 * (x * z - w * y), r21 = 2 * (y * z + w * x), r22 = 1 - 2 * (x * x + y * y), r10 = 2 * (x * y + w * z), r00 = 1 - 2 * (y * y + z * z);
        double xr = Math.atan2(r21, r22), yr = Math.asin(Math.max(-1, Math.min(1, -r20))), zr = Math.atan2(r10, r00);
        out[0] = (float) -Math.toDegrees(xr);
        out[1] = (float) Math.toDegrees(zr);
        out[2] = (float) -Math.toDegrees(yr);
    }

    static void slerp(double[] a, double[] b, double t, double[] out) {
        double dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3];
        double sign = dot < 0 ? -1 : 1;
        dot *= sign;
        double wa, wb;
        if (dot > 0.9995) { // nearly the same turn: a normalised lerp
            wa = 1 - t;
            wb = t * sign;
        } else {
            double th = Math.acos(dot), s = Math.sin(th);
            wa = Math.sin((1 - t) * th) / s;
            wb = Math.sin(t * th) / s * sign;
        }
        double n = 0;
        for (int i = 0; i < 4; i++) {
            out[i] = wa * a[i] + wb * b[i];
            n += out[i] * out[i];
        }
        n = 1 / Math.sqrt(n);
        for (int i = 0; i < 4; i++) out[i] *= n;
    }
}
