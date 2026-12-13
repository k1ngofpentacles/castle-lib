package dev.movingcastle.castlelib.rig.anim;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The key poses of one weapon kind for the combat slice (part 2), read from {@code assets/castlelib/rig/slice/<kind>.json} (written
 * by tools/rig/gen_combat_slice_poses.py; PROVISIONAL(combat-slice), the mace's PROVISIONAL(combat-slice-standin)) and turned into
 * clip JSON that {@link AnimClipDef#parse} reads, so the engine's curves, hand track, grip track, masks and smooth handover all apply.
 *
 * <p>A blow is one clip: the start posture at 0, the contact pose reached exactly at {@code W}, the end posture at {@code W + recover}.
 * The hand leads the body and the body the feet: each joint group's keys after 0 are shifted by its lag ({@code lag_ticks}: arm 0 so the
 * hand reaches the contact pose at W exactly, body 1, legs 2; PROVISIONAL(combat-slice)). A posture is a looped one-pose clip.
 * Pure: no client classes.
 */
public final class SliceSet {
    public static final double POSTURE_LENGTH = 60.0;
    private static final String[] ARM = {"shoulder", "elbow", "forearm", "wrist", "hand"};
    private static final String[] LEGS = {"hip", "knee", "ankle"};

    /** One pose: channel values by {@code joint|axis|side} (side as written in the rows: main, off or empty), whether a channel is px, the hand and grip tracks. */
    public record Pose(Map<String, Float> values, Map<String, Boolean> px, @Nullable float[] hand, @Nullable float[] grip) {
        public float value(String channel) {
            Float v = values.get(channel);
            return v == null ? 0F : v;
        }
    }

    public final String kind;
    public final int lagArm, lagBody, lagLegs;
    public final String easeToContact, easeToEnd, maskPosture, maskPostureIdle, maskBlow;
    private final Map<String, Pose> poses;
    private final Map<String, String> postures;
    private final Map<String, String> contacts;
    private final Map<String, String> ends;
    /** The file's "mirror_centre" (castle-lib 0.9.6.8-prov): written into every clip header, so a left-hander's centre rows (root yaw, roll, shift_x, waist) are mirrored. */
    private final boolean mirrorCentre;
    /**
     * The file's "root_carries_ground" (PROVISIONAL(poses-carry-ground), combat executive 2026-12-12): the poses' root.shift_y was solved with no leg
     * ground contact, so every posture and blow clip built here carries the flag ({@link AnimClipDef#rootCarriesGround()}, RigGroundFlag).
     */
    private final boolean rootCarriesGround;

    /** The ease per joint group (0 arm, 1 body, 2 legs), each [to_contact, to_end]; the active set (the file's "ease"). */
    private final String[][] easeGroups;
    /** The proposed set (the file's "ease_proposed"), read only when a debug switch asks for it ({@link #blowClip(String, String, String, int, int, boolean)}); null when the file has none. */
    @Nullable
    private final String[][] easeProposed;

    private SliceSet(String kind, int[] lag, String[][] ease, @Nullable String[][] proposed, String[] masks, Map<String, Pose> poses, Map<String, String> postures,
                     Map<String, String> contacts, Map<String, String> ends, boolean mirrorCentre, boolean rootCarriesGround) {
        this.ends = ends;
        this.mirrorCentre = mirrorCentre;
        this.rootCarriesGround = rootCarriesGround;
        this.easeGroups = ease;
        this.easeProposed = proposed;
        this.maskPostureIdle = masks[2];
        this.kind = kind;
        this.lagArm = lag[0];
        this.lagBody = lag[1];
        this.lagLegs = lag[2];
        this.easeToContact = ease[0][0];   // the arm's: the hand and grip tracks are the arm's
        this.easeToEnd = ease[0][1];
        this.maskPosture = masks[0];
        this.maskBlow = masks[1];
        this.poses = poses;
        this.postures = postures;
        this.contacts = contacts;
    }

    public static SliceSet parse(JsonObject o) {
        String kind = o.get("kind").getAsString();
        JsonObject lag = o.getAsJsonObject("lag_ticks");
        String[][] ease = easeOf(o.getAsJsonObject("ease"));
        String[][] proposed = o.has("ease_proposed") ? easeOf(o.getAsJsonObject("ease_proposed")) : null;
        JsonObject masks = o.getAsJsonObject("masks");
        Map<String, Pose> poses = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("poses").entrySet()) {
            poses.put(e.getKey(), pose(e.getValue().getAsJsonObject()));
        }
        Map<String, String> postures = strings(o.getAsJsonObject("postures"));
        Map<String, String> contacts = strings(o.getAsJsonObject("contacts"));
        for (String p : postures.values()) {
            if (!poses.containsKey(p)) throw new IllegalArgumentException("slice " + kind + ": posture pose " + p + " is not defined");
        }
        for (String p : contacts.values()) {
            if (!poses.containsKey(p)) throw new IllegalArgumentException("slice " + kind + ": contact pose " + p + " is not defined");
        }
        return new SliceSet(kind, new int[]{lag.get("arm").getAsInt(), lag.get("body").getAsInt(), lag.get("legs").getAsInt()},
                ease, proposed,
                new String[]{masks.get("posture").getAsString(), masks.get("blow").getAsString(),
                        masks.has("posture_idle") ? masks.get("posture_idle").getAsString() : masks.get("posture").getAsString()},
                poses, postures, contacts, o.has("ends") ? strings(o.getAsJsonObject("ends")) : Map.of(),
                o.has("mirror_centre") && o.get("mirror_centre").getAsBoolean(),
                o.has("root_carries_ground") && o.get("root_carries_ground").getAsBoolean());
    }

    private static final String[] GROUP_NAMES = {"arm", "body", "legs"};

    /**
     * The ease table: the old two-field form {@code {"to_contact", "to_end"}} reads as "all groups"; the per-group form is
     * {@code {"arm": {"to_contact", "to_end"}, "body": {...}, "legs": {...}}} (all three named).
     */
    private static String[][] easeOf(JsonObject e) {
        String[][] out = new String[3][];
        if (e.has("to_contact")) {
            for (int g = 0; g < 3; g++) out[g] = new String[]{e.get("to_contact").getAsString(), e.get("to_end").getAsString()};
            return out;
        }
        for (int g = 0; g < 3; g++) {
            JsonObject f = e.getAsJsonObject(GROUP_NAMES[g]);
            if (f == null) throw new IllegalArgumentException("ease: group " + GROUP_NAMES[g] + " is not named");
            out[g] = new String[]{f.get("to_contact").getAsString(), f.get("to_end").getAsString()};
        }
        return out;
    }

    /** True when the file carries a proposed ease set. */
    public boolean hasProposedEase() {
        return easeProposed != null;
    }

    /** The ease {@code span} (0 to the contact, 1 to the end) of a joint group (0 arm, 1 body, 2 legs); {@code proposed} reads the proposed set when the file has one. */
    public String easeOf(int group, int span, boolean proposed) {
        return (proposed && easeProposed != null ? easeProposed : easeGroups)[group][span];
    }

    private static Map<String, String> strings(JsonObject o) {
        Map<String, String> m = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : o.entrySet()) m.put(e.getKey(), e.getValue().getAsString());
        return m;
    }

    private static Pose pose(JsonObject p) {
        Map<String, Float> values = new LinkedHashMap<>();
        Map<String, Boolean> px = new LinkedHashMap<>();
        for (JsonElement el : p.getAsJsonArray("rows")) {
            JsonObject r = el.getAsJsonObject();
            String side = r.has("side") ? r.get("side").getAsString() : "";
            String key = r.get("joint").getAsString() + "|" + r.get("axis").getAsString() + "|" + side;
            boolean isPx = r.has("px");
            values.put(key, r.get(isPx ? "px" : "deg").getAsFloat());
            px.put(key, isPx);
        }
        float[] hand = null;
        if (p.has("hand")) {
            JsonObject h = p.getAsJsonObject("hand");
            hand = new float[6];
            for (int i = 0; i < 3; i++) {
                hand[i] = h.getAsJsonArray("pos_px").get(i).getAsFloat();
                hand[3 + i] = h.getAsJsonArray("rot_deg").get(i).getAsFloat();
            }
        }
        float[] grip = null;
        if (p.has("grip")) {
            grip = new float[3];
            for (int i = 0; i < 3; i++) grip[i] = p.getAsJsonArray("grip").get(i).getAsFloat();
        }
        return new Pose(values, px, hand, grip);
    }

    // ---- lookups ----

    public boolean has(String pose) {
        return poses.containsKey(pose);
    }

    public Pose pose(String name) {
        return poses.get(name);
    }

    private final Map<String, Boolean> movesHead = new java.util.HashMap<>();

    /**
     * True when the named pose has a non-zero row on a joint that can move the head: the body group (waist, neck, root) or the legs (hip, knee, ankle);
     * the arm joints cannot. Cached per pose (the carry has arm rows only; high has body rows). Client thread only.
     */
    public boolean movesHead(String poseName) {
        Boolean c = movesHead.get(poseName);
        if (c != null) return c;
        Pose p = poses.get(poseName);
        boolean moves = false;
        if (p != null) {
            for (Map.Entry<String, Float> e : p.values().entrySet()) {
                if (e.getValue() == 0F) continue;
                if (groupOf(e.getKey().substring(0, e.getKey().indexOf('|'))) != 0) {
                    moves = true;
                    break;
                }
            }
        }
        movesHead.put(poseName, moves);
        return moves;
    }

    /** The eight head-key rows of a pose ({@link HeadKeys#ROWS} order), 0 where the pose names none: the stored key. */
    public float[] liveRows(String poseName) {
        Pose p = poses.get(poseName);
        float[] out = new float[HeadKeys.N];
        for (int i = 0; i < out.length; i++) out[i] = p == null ? 0F : p.value(HeadKeys.channelOf(i));
        return out;
    }

    /** The pose of a posture name ({@code carry}, {@code high}, {@code low}, {@code point}), or null when this kind has none. */
    @Nullable
    public String poseOfPosture(String posture) {
        return postures.get(posture);
    }

    /** The contact pose of a blow name, or null. */
    @Nullable
    public String contactOf(String blow) {
        return contacts.get(blow);
    }

    /** The group a joint's rows belong to, for the lead: 0 hand (arm joints), 1 body (waist, neck, root), 2 feet (hip, knee, ankle). */
    public static int groupOf(String joint) {
        for (String a : ARM) if (a.equals(joint)) return 0;
        for (String l : LEGS) if (l.equals(joint)) return 2;
        return 1;
    }

    public int lagOf(int group) {
        return group == 0 ? lagArm : group == 1 ? lagBody : lagLegs;
    }

    // ---- clips ----

    /** The end posture name of a blow as the pose file's blows table says ({@code ends}), or null (an older file). */
    @Nullable
    public String endOf(String blow) {
        return ends.get(blow);
    }

    /** The looped one-pose clip of a posture pose while the player is moving (the upper-body mask: the legs walk). */
    public JsonObject postureClip(String pose) {
        return postureClip(pose, false);
    }

    /**
     * The looped one-pose clip of a posture pose (the posture layer). {@code standing}: the whole passed pose (every joint, the idle
     * stance; USER decisions.md:1087); else the upper-body clip the walk keeps its legs under.
     */
    public JsonObject postureClip(String pose, boolean standing) {
        return postureClip(pose, standing, false);
    }

    /**
     * {@link #postureClip(String, boolean)}; {@code live} adds the eight head-key rows ({@link HeadKeys#ROWS}, main side) the pose does not name, at 0, so the live
     * blend ({@code client/anim/SliceLive}) has a channel to write each of them into. The stored values stay as the clip's own.
     */
    public JsonObject postureClip(String pose, boolean standing, boolean live) {
        Pose p = poses.get(pose);
        JsonObject o = header("action", standing ? maskPostureIdle : maskPosture, "loop", POSTURE_LENGTH, 4, 4);
        List<String> channels = new ArrayList<>(p.values().keySet());
        if (live) for (int i = 0; i < HeadKeys.N; i++) if (!channels.contains(HeadKeys.channelOf(i))) channels.add(HeadKeys.channelOf(i));
        JsonArray keys = new JsonArray();
        for (double t : new double[]{0.0, POSTURE_LENGTH}) {
            keys.add(key(t, "linear", rowsAt(channels, new Pose[]{p}, new int[]{0}, p)));
        }
        o.add("keys", keys);
        tracks(o, new double[]{0.0, POSTURE_LENGTH}, new Pose[]{p, p}, "linear", "linear");
        return o;
    }

    /**
     * The blow clip: {@code start} at 0, {@code contact} reached by the hand at exactly {@code w} ticks, {@code end} reached by the hand at
     * {@code w + recover}; the body's keys come {@link #lagBody} later, the feet's {@link #lagLegs}. Length = the last key.
     */
    public JsonObject blowClip(String start, String contact, String end, int w, int recover) {
        return blowClip(start, contact, end, w, recover, false);
    }

    /**
     * {@link #blowClip(String, String, String, int, int)} with the ease per joint group (PROVISIONAL(combat-slice-ease-groups)):
     * every key carries the ease of the first group that put a row on it; a row of another group with a different ease says its own
     * ({@code "ease"} on the row), so the shared key at t = 0 needs no second key. With one ease for all groups (the shipped files) no
     * row carries one and the clip is the one it always was. {@code proposed}: the file's proposed set (a debug switch), else the active.
     */
    public JsonObject blowClip(String start, String contact, String end, int w, int recover, boolean proposed) {
        return blowClip(start, contact, end, w, recover, proposed, false);
    }

    /** As above; {@code live} adds the eight head-key rows the three poses do not name, at 0 (the arm's start key is then replaced live, {@link SliceLiveMath#blowRow}). */
    public JsonObject blowClip(String start, String contact, String end, int w, int recover, boolean proposed, boolean live) {
        Pose a = poses.get(start), c = poses.get(contact), e = poses.get(end);
        Pose[] seq = {a, c, e};
        // the union of the channels the three poses name (a pose that does not name one is at 0 there)
        Map<String, Boolean> channels = new LinkedHashMap<>();
        for (Pose p : seq) channels.putAll(p.px());
        if (live) for (int i = 0; i < HeadKeys.N; i++) channels.putIfAbsent(HeadKeys.channelOf(i), false);
        int maxLag = Math.max(lagArm, Math.max(lagBody, lagLegs));
        double length = w + recover + maxLag;
        TreeMap<Double, JsonObject> keys = new TreeMap<>();
        for (Map.Entry<String, Boolean> ch : channels.entrySet()) {
            String name = ch.getKey();
            String joint = name.substring(0, name.indexOf('|'));
            int group = groupOf(joint);
            int lag = lagOf(group);
            for (int i = 0; i < 3; i++) {
                double t = i == 0 ? 0.0 : (i == 1 ? w : w + recover) + lag;
                String ease = i == 2 ? "linear" : easeOf(group, i, proposed);
                JsonObject k = keys.computeIfAbsent(t, tt -> key(tt, ease, new JsonArray()));
                JsonObject r = row(name, ch.getValue(), seq[i].value(name));
                if (!k.get("ease").getAsString().equals(ease)) r.addProperty("ease", ease);
                k.getAsJsonArray("rows").add(r);
            }
        }
        JsonObject o = header("action", maskBlow, "none", length, 1, 3);
        o.addProperty("suppress_swing", true);
        JsonArray arr = new JsonArray();
        keys.values().forEach(arr::add);
        o.add("keys", arr);
        JsonArray markers = new JsonArray();
        JsonObject m = new JsonObject();
        m.addProperty("t", (double) w + lagArm);
        m.addProperty("id", "castlelib:contact");
        markers.add(m);
        o.add("markers", markers);
        tracks(o, new double[]{0.0, w + lagArm, w + recover + lagArm}, seq, easeToContact, easeToEnd);
        return o;
    }

    private JsonObject header(String layer, String mask, String loop, double length, double blendIn, double blendOut) {
        JsonObject o = new JsonObject();
        o.addProperty("format", 1);
        o.addProperty("layer", layer);
        o.addProperty("mask", mask);
        o.addProperty("loop", loop);
        o.addProperty("length", length);
        o.addProperty("blend_in", blendIn);
        o.addProperty("blend_out", blendOut);
        // part A2: the passed pose files state "root pivot hip" (docs/design/combat-slice-sword-poses.json units; the sheets' clip meta root_pivot hip);
        // without it the root's pitch and yaw turn the body about the feet
        o.addProperty("root_pivot", "hip");
        // DECIDED(slice-neck-offset-zero), USER 2026-12-11 (USER card 2026-12-11, "Head always follows the look"): the pose files' neck rows were authored against the chest;
        // the head now follows the look, so the loader ignores them (the face stays on the look) until the chief's pose files drop them
        o.addProperty("neck_rows", "ignore");
        if (mirrorCentre) o.addProperty("mirror_centre", true);
        if (rootCarriesGround) o.addProperty("root_carries_ground", true); // PROVISIONAL(poses-carry-ground)
        return o;
    }

    private static JsonObject key(double t, String ease, JsonArray rows) {
        JsonObject k = new JsonObject();
        k.addProperty("t", t);
        k.addProperty("ease", ease);
        k.add("rows", rows);
        return k;
    }

    private static JsonObject row(String channel, boolean px, float v) {
        String[] f = channel.split("\\|", -1);
        JsonObject r = new JsonObject();
        r.addProperty("joint", f[0]);
        r.addProperty("axis", f[1]);
        if (!f[2].isEmpty()) r.addProperty("side", f[2]);
        r.addProperty(px ? "px" : "deg", v);
        return r;
    }

    private JsonArray rowsAt(List<String> channels, Pose[] unused, int[] unusedIdx, Pose p) {
        JsonArray rows = new JsonArray();
        for (String ch : channels) rows.add(row(ch, Boolean.TRUE.equals(p.px().get(ch)), p.value(ch)));
        return rows;
    }

    /** The hand and grip tracks at the arm's key times (the hand leads: lag 0): written only when some pose names one. */
    private static void tracks(JsonObject o, double[] times, Pose[] seq, String ease0, String ease1) {
        boolean anyHand = false, anyGrip = false;
        for (Pose p : seq) {
            anyHand |= p.hand() != null;
            anyGrip |= p.grip() != null;
        }
        if (anyHand) {
            JsonArray hand = new JsonArray();
            for (int i = 0; i < times.length; i++) {
                float[] h = seq[i].hand() == null ? new float[6] : seq[i].hand();
                JsonObject k = new JsonObject();
                k.addProperty("t", times[i]);
                k.addProperty("ease", i == 0 ? ease0 : i == 1 ? ease1 : "linear");
                k.addProperty("side", "main");
                k.add("pos_px", vec(h, 0));
                k.add("rot_deg", vec(h, 3));
                hand.add(k);
            }
            JsonObject fp = new JsonObject();
            fp.add("hand", hand);
            o.add("first_person", fp);
        }
        if (anyGrip) {
            JsonArray grip = new JsonArray();
            for (int i = 0; i < times.length; i++) {
                float[] g = seq[i].grip() == null ? new float[3] : seq[i].grip();
                JsonObject k = new JsonObject();
                k.addProperty("t", times[i]);
                k.addProperty("ease", i == 0 ? ease0 : i == 1 ? ease1 : "linear");
                k.addProperty("side", "main");
                k.add("rot_deg", vec(g, 0));
                grip.add(k);
            }
            o.add("grip", grip);
        }
    }

    private static JsonArray vec(float[] a, int from) {
        JsonArray v = new JsonArray();
        for (int i = 0; i < 3; i++) v.add(a[from + i]);
        return v;
    }
}
