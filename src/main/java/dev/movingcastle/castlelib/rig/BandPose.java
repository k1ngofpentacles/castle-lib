package dev.movingcastle.castlelib.rig;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.physiology.BodyBand;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Rig P4c: the maths and data of the body-state band pose offsets (design castle-lib-elbows 5b, physiology section 6.2).
 * Pure: Gson and {@link RigJoints} only, so the headless tests reach it. The client half is {@code client.rig.BandPoseModifier}.
 *
 * <p>Data: one file per band or flag, {@code assets/castlelib/pose_bands/<name>.json}, names {@link #NAMES}
 * ({@code worn spent surge crash} for the bands, {@code cold hot tremor} for the flags; FRESH has no file). Keys (all
 * optional, degrees unless noted, all in the anatomical convention of {@code joints.json}):
 * <ul>
 * <li>{@code main_arm_flexion}, {@code off_arm_flexion}: shoulder flexion offset (positive raises the arm forward, a droop is
 * negative); {@code main_arm_abduction}, {@code off_arm_abduction}: shoulder abduction (positive away from the body);</li>
 * <li>{@code elbow_flexion}: both elbows, added; {@code head_flexion}: neck flexion (positive nods down);</li>
 * <li>{@code item_pitch}: the held item's tip down, degrees (positive tip down);</li>
 * <li>{@code bob_hz}, {@code bob_waist_deg} (waist flexion amplitude), {@code bob_shoulder_px} (shoulder elevation amplitude,
 * px): the breathing bob; {@code tremor_hz}, {@code tremor_deg}: a forearm tremor (elbow and wrist flexion).</li>
 * </ul>
 * A band file and every flag file present are summed; each file's waves keep their own frequency, so a band change fades one
 * wave out and the next in with no phase jump. Keys starting {@code _} (such as {@code _note}) are ignored.
 */
public final class BandPose {
    public static final String[] NAMES = {"worn", "spent", "surge", "crash", "cold", "hot", "tremor"};
    public static final String[] KEYS = {"main_arm_flexion", "off_arm_flexion", "main_arm_abduction", "off_arm_abduction",
            "elbow_flexion", "item_pitch", "head_flexion", "bob_hz", "bob_waist_deg", "bob_shoulder_px", "tremor_hz", "tremor_deg"};
    private static final int MAIN_FLEX = 0, OFF_FLEX = 1, MAIN_ABD = 2, OFF_ABD = 3, ELBOW = 4, ITEM = 5, HEAD = 6,
            BOB_HZ = 7, BOB_WAIST = 8, BOB_SHOULDER = 9, TREMOR_HZ = 10, TREMOR_DEG = 11;

    /** Evaluated output slots (degrees, shoulder elevation in px). */
    public static final int E_MAIN_FLEX = 0, E_OFF_FLEX = 1, E_MAIN_ABD = 2, E_OFF_ABD = 3, E_ELBOW = 4, E_ITEM = 5, E_HEAD = 6,
            E_WAIST = 7, E_SHOULDER = 8, E_TREMOR = 9, E_SIZE = 10;

    /** The blend time on a band change. */
    public static final double BLEND_SECONDS = 0.5;
    private static final double NANOS = 1.0E9;

    private BandPose() {
    }

    /** One file's twelve numbers, in {@link #KEYS} order. */
    public static final class Offsets {
        public final double[] v = new double[KEYS.length];
    }

    /** All files: index 0 FRESH (always empty), 1..4 the bands, then the flags. */
    public static final class Table {
        private final Offsets[] bands = new Offsets[5];
        private final Offsets cold, hot, tremor;

        Table(Offsets[] named) {
            for (int i = 0; i < 5; i++) bands[i] = i == 0 ? new Offsets() : named[i - 1];
            cold = named[4];
            hot = named[5];
            tremor = named[6];
        }

        public Offsets band(int band) {
            return band >= 0 && band < 5 ? bands[band] : bands[0];
        }

        /** True when the byte asks for no offset at all (FRESH, no flags): the caller returns at once. */
        public static boolean idle(byte b) {
            return b == 0;
        }

        /** Adds the offsets of a band byte, evaluated at {@code seconds}, onto {@code out} (size {@link #E_SIZE}). */
        public void eval(byte b, double seconds, double[] out) {
            addFiles(band(BodyBand.band(b)), BodyBand.cold(b) ? cold : null, BodyBand.hot(b) ? hot : null,
                    BodyBand.tremor(b) ? tremor : null, seconds, out);
        }

        private static void addFiles(Offsets a, Offsets c, Offsets h, Offsets t, double seconds, double[] out) {
            add(a, seconds, out);
            if (c != null) add(c, seconds, out);
            if (h != null) add(h, seconds, out);
            if (t != null) add(t, seconds, out);
        }

        private static void add(Offsets o, double s, double[] out) {
            double[] v = o.v;
            out[E_MAIN_FLEX] += v[MAIN_FLEX];
            out[E_OFF_FLEX] += v[OFF_FLEX];
            out[E_MAIN_ABD] += v[MAIN_ABD];
            out[E_OFF_ABD] += v[OFF_ABD];
            out[E_ELBOW] += v[ELBOW];
            out[E_ITEM] += v[ITEM];
            out[E_HEAD] += v[HEAD];
            out[E_WAIST] += wave(v[BOB_HZ], s) * v[BOB_WAIST];
            out[E_SHOULDER] += 0.5 * (1.0 + wave(v[BOB_HZ], s)) * v[BOB_SHOULDER];
            out[E_TREMOR] += wave(v[TREMOR_HZ], s) * v[TREMOR_DEG];
        }

        /** The static slots only (no waves): what the item frame hook reads. */
        public double itemPitch(byte b) {
            return band(BodyBand.band(b)).v[ITEM] + (BodyBand.cold(b) ? cold.v[ITEM] : 0) + (BodyBand.hot(b) ? hot.v[ITEM] : 0)
                    + (BodyBand.tremor(b) ? tremor.v[ITEM] : 0);
        }

        /**
         * Every way the data can leave its axis: each band summed with each flag combination, a static value plus a wave
         * amplitude against the {@code joints.json} range of the axis it lands on, from a neutral pose (all angles 0).
         */
        public List<String> violations(RigJoints joints) {
            List<String> bad = new ArrayList<>();
            for (int band = 0; band < 5; band++) {
                for (int flags = 0; flags < 8; flags++) {
                    double[] s = new double[KEYS.length];
                    double[] bobAmpWaist = {0}, bobAmpShoulder = {0}, tremorAmp = {0};
                    Offsets[] files = {bands[band], (flags & 1) != 0 ? cold : null, (flags & 2) != 0 ? hot : null,
                            (flags & 4) != 0 ? tremor : null};
                    for (Offsets f : files) {
                        if (f == null) continue;
                        for (int i = 0; i < s.length; i++) s[i] += f.v[i];
                        bobAmpWaist[0] += Math.abs(f.v[BOB_WAIST]);
                        bobAmpShoulder[0] += Math.abs(f.v[BOB_SHOULDER]);
                        tremorAmp[0] += Math.abs(f.v[TREMOR_DEG]);
                    }
                    String at = " (band " + band + ", flags " + flags + ")";
                    range(joints, bad, "shoulder", "flexion", s[MAIN_FLEX], 0, at);
                    range(joints, bad, "shoulder", "flexion", s[OFF_FLEX], 0, at);
                    range(joints, bad, "shoulder", "abduction", s[MAIN_ABD], 0, at);
                    range(joints, bad, "shoulder", "abduction", s[OFF_ABD], 0, at);
                    range(joints, bad, "elbow", "flexion", s[ELBOW], tremorAmp[0], at);
                    range(joints, bad, "wrist", "flexion", 0, tremorAmp[0], at);
                    range(joints, bad, "neck", "flexion", s[HEAD], 0, at);
                    range(joints, bad, "waist", "flexion", 0, bobAmpWaist[0], at);
                    range(joints, bad, "shoulder", "elevation", bobAmpShoulder[0] / 2.0, bobAmpShoulder[0] / 2.0, at);
                    if (Math.abs(s[ITEM]) > 45.0) bad.add("item_pitch " + s[ITEM] + " beyond 45 degrees" + at);
                    for (int i = 0; i < s.length; i++) {
                        if (s[i] != s[i] || Double.isInfinite(s[i])) bad.add(KEYS[i] + " is not finite" + at);
                    }
                }
            }
            return bad;
        }

        private static void range(RigJoints joints, List<String> bad, String joint, String axis, double centre, double amp,
                                  String at) {
            RigJoints.Axis a = joints.joint(joint).axis(axis);
            if (centre - amp < a.min() - 1.0E-9 || centre + amp > a.max() + 1.0E-9) {
                bad.add(joint + "." + axis + " " + (centre - amp) + ".." + (centre + amp) + " outside " + a.min() + ".." + a.max() + at);
            }
        }
    }

    /** A pure sine of time: {@code sin(2 pi hz t)}; 0 when the frequency is 0. */
    public static double wave(double hz, double seconds) {
        return hz == 0.0 ? 0.0 : Math.sin(2.0 * Math.PI * hz * seconds);
    }

    /**
     * The weight of the new band after a change: 0 at the change, 1 after {@link #BLEND_SECONDS}, eased (smoothstep).
     * A change time of 0 means no change was seen: 1.
     */
    public static double blend(long nowNanos, long changedNanos) {
        if (changedNanos == 0L) return 1.0;
        double t = (nowNanos - changedNanos) / (BLEND_SECONDS * NANOS);
        if (t <= 0.0) return 0.0;
        if (t >= 1.0) return 1.0;
        return t * t * (3.0 - 2.0 * t);
    }

    /** {@code out = a + (b - a) * w}, slot by slot. */
    public static void lerp(double[] a, double[] b, double w, double[] out) {
        for (int i = 0; i < E_SIZE; i++) out[i] = a[i] + (b[i] - a[i]) * w;
    }

    // ---- data ----

    /** Parses one file's object; throws IllegalArgumentException naming {@code source} on a bad value or unknown key. */
    public static Offsets parseFile(JsonElement el, String source) {
        if (el == null || !el.isJsonObject()) throw new IllegalArgumentException(source + ": not an object");
        Offsets o = new Offsets();
        for (Map.Entry<String, JsonElement> e : el.getAsJsonObject().entrySet()) {
            String k = e.getKey();
            if (k.startsWith("_")) continue;
            int idx = -1;
            for (int i = 0; i < KEYS.length; i++) {
                if (KEYS[i].equals(k)) idx = i;
            }
            if (idx < 0) throw new IllegalArgumentException(source + ": unknown key " + k);
            if (!e.getValue().isJsonPrimitive() || !e.getValue().getAsJsonPrimitive().isNumber()) {
                throw new IllegalArgumentException(source + ": " + k + " is not a number");
            }
            double d = e.getValue().getAsDouble();
            if (d != d || Double.isInfinite(d)) throw new IllegalArgumentException(source + ": " + k + " is not finite");
            o.v[idx] = d;
        }
        return o;
    }

    /** Builds a table from parsed files by name; a missing name is an empty file (no offset). */
    public static Table table(Map<String, Offsets> files) {
        Offsets[] named = new Offsets[NAMES.length];
        for (int i = 0; i < NAMES.length; i++) {
            Offsets o = files.get(NAMES[i]);
            named[i] = o == null ? new Offsets() : o;
        }
        return new Table(named);
    }

    public static final String RESOURCE_DIR = "/assets/castlelib/pose_bands/";

    /** The files inside the Castle Lib jar (tests, and the table until the first reload). */
    public static Table loadBundled() {
        Map<String, Offsets> files = new java.util.HashMap<>();
        for (String n : NAMES) {
            try (InputStream in = BandPose.class.getResourceAsStream(RESOURCE_DIR + n + ".json")) {
                if (in == null) continue;
                try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                    files.put(n, parseFile(JsonParser.parseReader(r), RESOURCE_DIR + n + ".json"));
                }
            } catch (java.io.IOException ex) {
                throw new IllegalStateException("cannot read " + n, ex);
            }
        }
        return table(files);
    }

    /** The empty table: nothing changes. */
    public static Table empty() {
        return table(Map.of());
    }

    /** Whether a JSON object is what {@link #parseFile} accepts, without throwing (reload listener helper). */
    public static JsonObject asObject(JsonElement el) {
        return el != null && el.isJsonObject() ? el.getAsJsonObject() : null;
    }
}
