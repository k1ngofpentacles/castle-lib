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
    public record Hold(boolean forearm, float[] gripPx, float[] rotDeg, float[] handle, Matrix4f matrix, float[] alongPx) {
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
        Matrix4f m = new Matrix4f().rotateZYX(rotDeg[2] * RAD, rotDeg[1] * RAD, rotDeg[0] * RAD).translate(-gripPx[0] / 16F, -gripPx[1] / 16F, -gripPx[2] / 16F);
        return new Hold(forearm, gripPx.clone(), rotDeg.clone(), handle.clone(), m, alongPx == null ? null : alongPx.clone());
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
        float[] grip = new float[3], rot = new float[3], handle = DEFAULT_HANDLE.clone(), along = null;
        for (var f : o.entrySet()) {
            String name = f.getKey();
            JsonElement v = f.getValue();
            switch (name) {
                case "bone" -> {
                    String s = v.isJsonPrimitive() && v.getAsJsonPrimitive().isString() ? v.getAsString() : null;
                    if (BONE_HAND.equals(s)) forearm = false;
                    else if (BONE_FOREARM.equals(s)) forearm = true;
                    else skipped.add(where + "bone dropped: must be \"hand\" or \"forearm\", got " + v);
                }
                case "grip_px" -> grip = vec3(v, grip, where + name, skipped);
                case "rot_deg" -> rot = vec3(v, rot, where + name, skipped);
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
        return build(forearm, grip, rot, handle, along);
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
