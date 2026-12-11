package dev.movingcastle.castlelib.client.rig;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * PROVISIONAL(c80-hand-frame) (lq-406 G1 part b, USER decisions.md:809 and :811): the {@code holds} table of {@code rig/joints.json}, pure
 * (gson and JOML only). An entry is a zero-freedom hold bone: {@code bone} ({@code hand}, the default, or {@code forearm}: a strapped
 * shield is parented to the forearm's frame), {@code grip_px} (the item-frame point moved to the fist), {@code rot_deg} (how the object
 * sits in the hand, a fixed rotation about the fist, Rz Ry Rx) and {@code handle} (the handle's axis in the item frame, normalised here;
 * the clip's grip channel slides the item along it). Entry keys: {@code default}, {@code kind:wand}, {@code tag:<id>}, {@code item:<id>};
 * the precedence at run time is item, wand, tag, default (as {@code first_person.json c_grip}). A bad entry key is skipped and a bad
 * field is dropped (the field takes its default); each is one named line in {@link Table#skipped}.
 */
public final class RigHolds {
    public static final String DEFAULT = "default", WAND = "kind:wand";
    public static final String BONE_HAND = "hand", BONE_FOREARM = "forearm";
    /** PROVISIONAL(c80-hand-frame): the handle axis of an entry that names none: the item sprite's up axis. */
    public static final float[] DEFAULT_HANDLE = {0F, 1F, 0F};
    private static final float RAD = (float) (Math.PI / 180.0);

    private RigHolds() {
    }

    /** One hold. {@code matrix} = Rz Ry Rx(rot_deg) x translate(-grip_px / 16), composed once at load. */
    public record Hold(boolean forearm, float[] gripPx, float[] rotDeg, float[] handle, Matrix4f matrix, float[] alongPx,
                       dev.movingcastle.castlelib.rig.CarryGroundMath.Limits ground, Matrix4f lean0, Matrix4f lean0Inv) {
        /** lq-440g (ground probe): {@code ground} is the entry's optional ground-probe limits; null when absent (the probe then asks nothing for the item). */
        public Hold(boolean forearm, float[] gripPx, float[] rotDeg, float[] handle, Matrix4f matrix, float[] alongPx) {
            this(forearm, gripPx, rotDeg, handle, matrix, alongPx, null, null, null);
        }

        /**
         * Combat meshes stage A: true when the entry names {@code fist_px}. The grip channel's delta is then taken in the frame the hold leaves
         * (the hand's), about the fist point, not about the item's own origin: {@code lean0Inv x delta x lean0}, where {@code lean0} is the
         * hold with the grip at the frame's origin ({@code R x T(-grip)}). Entries without it keep the delta as it was.
         */
        public boolean leansInFrame() {
            return lean0 != null;
        }

        public boolean isIdentity() {
            return matrix.equals(RigHold.IDENTITY, 1e-7F);
        }

        /** True when the entry names an {@code along_px} range ({@code alongPx} is then {min, max}; null: no slide allowed). */
        public boolean hasAlong() {
            return alongPx != null;
        }

        /** lq-406 G7 (USER decisions.md:821): the clip grip channel's slide, clamped to this hold's range (0 when it has none). No allocation. */
        public float clampAlong(float along) {
            if (alongPx == null) return 0F;
            return Math.max(alongPx[0], Math.min(alongPx[1], along));
        }
    }

    /**
     * The frame a held item is drawn in, before its display transform: ItemInHandLayer.renderArmWithItem's XP -90, YP 180 and translate
     * (+-1/16, 0.125, -0.625) (ItemInHandLayer.java:67-70), then the hold's matrix (ItemInHandLayerRigMixin, not for the identity hold).
     * Pure; the guard's item boxes ({@code RigItemExtent}) are measured in it.
     */
    public static Matrix4f itemFrame(boolean left, Hold hold) {
        Matrix4f m = new Matrix4f().rotateX((float) Math.toRadians(-90.0)).rotateY((float) Math.toRadians(180.0))
                .translate((left ? -1F : 1F) / 16.0F, 0.125F, -0.625F);
        if (!hold.isIdentity()) m.mul(hold.matrix());
        return m;
    }

    /**
     * The boxes of {@code box} (measured in {@code frame}, {@link #itemFrame}) as drawn once the clip's grip delta {@code delta} is multiplied
     * after the hold: {@code frame * delta * frame^-1 * box}, written into {@code out} (reused when its length fits, else a new array). Pure
     * (no client class), so the guard's item box follows the item as the draw places it.
     */
    public static float[] moveByGrip(float[] box, Matrix4f frame, Matrix4f delta, float[] out) {
        if (out == null || out.length != box.length) out = new float[box.length];
        float[] t = new float[16];
        new Matrix4f(frame).mul(delta).mul(new Matrix4f(frame).invert()).get(t);
        float[] one = new float[12];
        for (int o = 0; o + 12 <= box.length; o += 12) {
            System.arraycopy(box, o, one, 0, 12);
            dev.movingcastle.castlelib.rig.math.RigObb.transform(t, one, one);
            System.arraycopy(one, 0, out, o, 12);
        }
        return out;
    }

    /** The identity hold on the hand: the shipped default. */
    public static final Hold IDENTITY = build(false, new float[3], new float[3], DEFAULT_HANDLE);

    /** {@code entries}: keyed as in the file (file order); {@code skipped}: one line per dropped entry or field. */
    public record Table(Map<String, Hold> entries, Hold dflt, List<String> skipped) {
        public static final Table EMPTY = new Table(Map.of(), IDENTITY, List.of());
    }

    public static Hold build(boolean forearm, float[] gripPx, float[] rotDeg, float[] handle) {
        return build(forearm, gripPx, rotDeg, handle, null);
    }

    /** {@code alongPx}: {min, max} of the grip's slide along the handle in item px, or null for none. */
    public static Hold build(boolean forearm, float[] gripPx, float[] rotDeg, float[] handle, float[] alongPx) {
        return build(forearm, gripPx, rotDeg, handle, alongPx, null);
    }

    /** {@code ground}: the ground-probe limits of the entry, or null. */
    public static Hold build(boolean forearm, float[] gripPx, float[] rotDeg, float[] handle, float[] alongPx, dev.movingcastle.castlelib.rig.CarryGroundMath.Limits ground) {
        return build(forearm, gripPx, rotDeg, handle, alongPx, ground, null);
    }

    /**
     * {@code fistPx}: the point of the hold's output frame (px) the grip lands on, or null for the origin (and the delta as before). With it the
     * hold is {@code T(fist) x R x T(-grip)} and the grip channel turns about the fist (see {@link Hold#leansInFrame}).
     */
    public static Hold build(boolean forearm, float[] gripPx, float[] rotDeg, float[] handle, float[] alongPx, dev.movingcastle.castlelib.rig.CarryGroundMath.Limits ground, float[] fistPx) {
        Matrix4f h0 = new Matrix4f().rotateZYX(rotDeg[2] * RAD, rotDeg[1] * RAD, rotDeg[0] * RAD).translate(-gripPx[0] / 16F, -gripPx[1] / 16F, -gripPx[2] / 16F);
        Matrix4f m = fistPx == null ? h0 : new Matrix4f().translate(fistPx[0] / 16F, fistPx[1] / 16F, fistPx[2] / 16F).mul(h0);
        return new Hold(forearm, gripPx.clone(), rotDeg.clone(), handle.clone(), m, alongPx == null ? null : alongPx.clone(), ground,
                fistPx == null ? null : h0, fistPx == null ? null : new Matrix4f(h0).invert());
    }

    /** Parses the {@code holds} element (null or absent: the empty table); never throws. */
    public static Table parse(JsonElement el) {
        List<String> skipped = new ArrayList<>();
        Map<String, Hold> out = new LinkedHashMap<>();
        Hold dflt = IDENTITY;
        if (el == null) return Table.EMPTY;
        if (!el.isJsonObject()) {
            skipped.add("holds skipped: not an object");
            return new Table(Map.of(), IDENTITY, List.copyOf(skipped));
        }
        for (var e : el.getAsJsonObject().entrySet()) {
            String key = e.getKey();
            if (key.startsWith("_")) continue; // _comment and the like
            boolean ok = key.equals(DEFAULT) || key.equals(WAND) || (key.startsWith("tag:") || key.startsWith("item:")) && key.indexOf(':') < key.length() - 1;
            if (!ok) {
                skipped.add("holds[" + key + "] skipped: the key must be default, kind:wand, tag:<id> or item:<id>");
                continue;
            }
            if (!e.getValue().isJsonObject()) {
                skipped.add("holds[" + key + "] skipped: not an object");
                continue;
            }
            Hold h = entry(key, e.getValue().getAsJsonObject(), skipped);
            if (key.equals(DEFAULT)) dflt = h;
            else out.put(key, h);
        }
        return new Table(java.util.Collections.unmodifiableMap(out), dflt, List.copyOf(skipped));
    }

    private static Hold entry(String key, JsonObject o, List<String> skipped) {
        String where = "holds[" + key + "].";
        boolean forearm = false;
        float[] grip = new float[3], rot = new float[3], handle = DEFAULT_HANDLE.clone(), along = null, fist = null;
        dev.movingcastle.castlelib.rig.CarryGroundMath.Limits ground = null;
        for (var f : o.entrySet()) {
            String name = f.getKey();
            JsonElement v = f.getValue();
            if (name.startsWith("_")) continue; // _ground and the like: comments
            switch (name) {
                case "ground" -> ground = ground(v, where + name, skipped);
                case "bone" -> {
                    String s = v.isJsonPrimitive() && v.getAsJsonPrimitive().isString() ? v.getAsString() : null;
                    if (BONE_HAND.equals(s)) forearm = false;
                    else if (BONE_FOREARM.equals(s)) forearm = true;
                    else skipped.add(where + "bone dropped: must be \"hand\" or \"forearm\", got " + v);
                }
                case "grip_px" -> grip = vec3(v, grip, where + name, skipped);
                case "rot_deg" -> rot = vec3(v, rot, where + name, skipped);
                case "fist_px" -> fist = vec3(v, null, where + name, skipped);
                case "handle" -> {
                    float[] h = vec3(v, null, where + name, skipped);
                    if (h != null) {
                        double len = Math.sqrt((double) h[0] * h[0] + (double) h[1] * h[1] + (double) h[2] * h[2]);
                        if (len < 1e-6) skipped.add(where + "handle dropped: the axis has no length");
                        else handle = new float[] {(float) (h[0] / len), (float) (h[1] / len), (float) (h[2] / len)};
                    }
                }
                case "along_px" -> {
                    float[] r = null;
                    if (v.isJsonArray() && v.getAsJsonArray().size() == 2) {
                        float[] t = new float[2];
                        boolean ok = true;
                        for (int i = 0; i < 2 && ok; i++) {
                            JsonElement c = v.getAsJsonArray().get(i);
                            if (!c.isJsonPrimitive() || !((JsonPrimitive) c).isNumber()) ok = false;
                            else {
                                t[i] = c.getAsFloat();
                                ok = Float.isFinite(t[i]);
                            }
                        }
                        if (ok && t[0] > t[1]) skipped.add(where + name + " dropped: min " + t[0] + " is above max " + t[1]);
                        else if (ok) r = t;
                        else skipped.add(where + name + " dropped: must be [min, max], two numbers, got " + v);
                    } else skipped.add(where + name + " dropped: must be [min, max], two numbers, got " + v);
                    along = r;
                }
                default -> skipped.add(where + name + " dropped: unknown field");
            }
        }
        return build(forearm, grip, rot, handle, along, ground, fist);
    }

    /**
     * lq-440g, PLACEHOLDER(ground-probe): {@code {"lift_px": [min, max], "tilt_deg": [min, max], "tau_s": s}}; all three required, tilt min at least 0,
     * tau above 0. A bad value drops the whole key (the probe then asks nothing for the item) with one named line.
     */
    private static dev.movingcastle.castlelib.rig.CarryGroundMath.Limits ground(JsonElement v, String where, List<String> skipped) {
        if (!v.isJsonObject()) {
            skipped.add(where + " dropped: not an object");
            return null;
        }
        JsonObject o = v.getAsJsonObject();
        float[] lift = pair(o.get("lift_px")), tilt = pair(o.get("tilt_deg"));
        float tau = Float.NaN;
        if (o.get("tau_s") instanceof JsonPrimitive p && p.isNumber()) tau = p.getAsFloat();
        if (lift == null || tilt == null || !(tau > 0F) || !Float.isFinite(tau) || lift[0] > lift[1] || tilt[0] > tilt[1] || tilt[0] < 0F) {
            skipped.add(where + " dropped: needs lift_px [min, max], tilt_deg [min >= 0, max] and tau_s > 0, got " + v);
            return null;
        }
        return new dev.movingcastle.castlelib.rig.CarryGroundMath.Limits(lift[0], lift[1], tilt[0], tilt[1], tau);
    }

    private static float[] pair(JsonElement v) {
        if (v == null || !v.isJsonArray() || v.getAsJsonArray().size() != 2) return null;
        float[] r = new float[2];
        for (int i = 0; i < 2; i++) {
            JsonElement c = v.getAsJsonArray().get(i);
            if (!c.isJsonPrimitive() || !((JsonPrimitive) c).isNumber()) return null;
            r[i] = c.getAsFloat();
            if (!Float.isFinite(r[i])) return null;
        }
        return r;
    }

    /** A list of 3 finite numbers, else {@code fallback} and one dropped line. */
    private static float[] vec3(JsonElement v, float[] fallback, String where, List<String> skipped) {
        if (v.isJsonArray() && v.getAsJsonArray().size() == 3) {
            float[] r = new float[3];
            boolean ok = true;
            for (int i = 0; i < 3 && ok; i++) {
                JsonElement c = v.getAsJsonArray().get(i);
                if (!c.isJsonPrimitive() || !((JsonPrimitive) c).isNumber()) ok = false;
                else {
                    r[i] = c.getAsFloat();
                    ok = Float.isFinite(r[i]);
                }
            }
            if (ok) return r;
        }
        skipped.add(where + " dropped: must be a list of 3 numbers, got " + v);
        return fallback;
    }
}
