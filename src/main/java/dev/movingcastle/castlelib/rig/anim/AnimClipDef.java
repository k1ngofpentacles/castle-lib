package dev.movingcastle.castlelib.rig.anim;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.RigPoseDef;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Castle Lib animation, batch 0 part A: an animation clip file {@code assets/<ns>/rig/clips/<path>.json} parsed once
 * into an immutable compiled clip (design castle-lib-anim-batch0 section 1, castle-lib-animation-api "The clip file").
 * Pure: Gson, slf4j and the rig table only, no Minecraft class.
 *
 * <p>Unfrozen before Castle Lib animation 1.0: names may change.
 *
 * <p><b>Compiled form.</b> A channel is one (joint, axis, side) triple, with its joint's slot in the table, its side code
 * ({@link AnimSide}) and whether its axis is in px. Each channel has its own sorted key times, values and ease codes in
 * flat arrays; {@link #sample} fills one value per channel and allocates nothing. Values are anatomical degrees (px for
 * a px axis), as pose rows are.
 *
 * <p><b>Strictness.</b> An unknown layer, mask, mode, loop, phase, view or ease, a {@code format} other than 1, a missing
 * or bad length / key, or a cap exceeded refuses the file (one WARN naming the source and the field; {@link #parse}
 * returns null). An unknown joint, axis or side, a bad value or a repeated channel in one key drops that row (one WARN);
 * a file left with no usable row is refused. With {@code -Dcastlelib.anim.strict=true} a dropped row refuses the file.
 * A bad {@code entry} or {@code planted} field refuses the whole file in strict and lenient mode alike; unknown keys inside a planted span are ignored.
 */
public final class AnimClipDef {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");

    /** JVM property that turns every dropped row into a refused file (LANE). */
    public static final String STRICT_PROPERTY = "castlelib.anim.strict";
    /** PROVISIONAL(castle-lib-anim-caps): GUESS until measured; over a cap the file is refused. */
    public static final int MAX_LENGTH_TICKS = 1200, MAX_KEYS = 256, MAX_CHANNELS = 64;
    /** The first_person cue is clamped to these at parse (spec section 7). */
    public static final float CUE_MAX_PX = 2F, CUE_MAX_DEG = 1.5F;
    /** A hand key past these draws one WARN per clip at parse (the value is kept: an author may move the hand anywhere). */
    public static final float HAND_WARN_PX = 16F, HAND_WARN_DEG = 180F;
    /** lq-406 G1b: a grip key past these draws one WARN per clip at parse (kept). */
    public static final float GRIP_WARN_PX = 6F, GRIP_WARN_DEG = 90F;

    private static final Pattern MARKER_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Pattern STATE_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    public enum Layer {
        OFFSET, TELL, ACTION, GESTURE, LOCOMOTION;

        public final String id = name().toLowerCase(Locale.ROOT);

        static Layer of(String s) {
            for (Layer l : values()) if (l.id.equals(s)) return l;
            return null;
        }
    }

    public enum Loop {
        NONE, LOOP, HOLD;

        public final String id = name().toLowerCase(Locale.ROOT);

        static Loop of(String s) {
            for (Loop l : values()) if (l.id.equals(s)) return l;
            return null;
        }
    }

    /** Declared in the order of the codes {@link #sample} switches on. */
    public enum Ease {
        LINEAR, IN, OUT, IN_OUT, STEP, SMOOTH;

        public final String id = name().toLowerCase(Locale.ROOT);

        static Ease of(String s) {
            for (Ease e : values()) if (e.id.equals(s)) return e;
            return null;
        }
    }

    /** The clock a clip runs on: ticks ({@code TIME}), travelled distance, a 0..1 state, or the body's item use ticks ({@code USE}). */
    public enum PhaseKind {
        TIME, DISTANCE, STATE, USE
    }

    /** What advances the clip: {@code time}; {@code distance} (stride in px); {@code state:<id>} (a 0..1 state scrubs it); {@code use} (the use ticks plus the partial tick, 0 when not using). */
    public record Phase(PhaseKind kind, float stridePx, String stateId) {
    }

    /** A cosmetic marker: {@code id} is namespaced ({@code castlelib:contact}, {@code footfall}, ...). */
    public record Marker(double t, String id) {
    }

    /** One first-person cue key, after the clamp (|push_px|, |dip_px| at most 2, |roll_deg| at most 1.5). */
    public record Cue(double t, Ease ease, float pushPx, float dipPx, float rollDeg) {
    }

    /**
     * Side codes of {@code first_person.hand} and {@code hide}: the main hand and the off hand (not left and right).
     *
     * <p><b>Authored for the right arm</b> (lq-214 P2c): the keys of {@code first_person.hand} and of {@code grip} are written for the
     * right arm; on the left arm (a left-handed player's main hand, a right-handed player's off hand) the key's x position and its y
     * and z rotations are negated before use ({@code AnimHandMath.mirrorLeft}), as vanilla does for its left-hand item transforms.
     * The connected-limb check ({@code AnimHandRootCheck}) therefore checks a key against the right arm only.
     */
    public static final int HAND_MAIN = 0, HAND_OFF = 1;

    /**
     * {@code main}, {@code off}: the hand tracks (null when that side has no keys, lq-214 P2); {@code cue}: clamped;
     * {@code hide}: bit 1 main, bit 2 off, the sides whose vanilla hand is not drawn while the clip plays.
     */
    public record FirstPerson(AnimHandTrack main, AnimHandTrack off, List<Cue> cue, int hide) {
        public AnimHandTrack hand(int side) {
            return side == HAND_MAIN ? main : off;
        }

        public boolean hides(int side) {
            return (hide & (1 << side)) != 0;
        }
    }

    private final String source;
    private final Layer layer;
    private final AnimMask mask;
    private final RigPoseDef.Mode mode;
    private final double length;
    private final Loop loop;
    private final Phase phase;
    private final double blendIn, blendOut;
    private final RigPoseDef.View view;
    private final String group;
    private final List<Marker> markers;
    private final FirstPerson firstPerson;
    private final int droppedRows;
    private final int keyCount;
    private final int groups;
    private AnimHandTrack[] grip; // set once by the parser: lq-406 G1b, index HAND_MAIN / HAND_OFF; along_px in the pos y slot; null when the file has no grip block
    private boolean rootHip; // set once by the parser
    private boolean bodyYawLook; // set once by the parser
    private boolean suppressSwing; // set once by the parser (lq-344 S3b)
    private boolean mirrorCentre; // set once by the parser (one-pass part 4 item 4)
    private int hideItem; // set once by the parser (lq-344 S3t): HIDE_MAIN | HIDE_OFF bits, 0 none
    private boolean suppressEquip; // set once by the parser (lq-344 S3t)
    private NeckRows neckRows = NeckRows.OFFSET; // set once by the parser
    private int[][] neckAdd; // CHEST only: per channel, the channels whose samples the neck row takes on (null for any other channel); set once by the parser

    /**
     * What a clip's neck rows mean (PROVISIONAL(head-follows-look), USER card 2026-12-11 "Head always follows the look"): the drawn face is the
     * player's look plus an offset, never a fixed angle. {@code OFFSET} (the default, JSON {@code "neck_rows": "offset"}): the rows are that offset
     * (yaw, pitch, roll about the look). {@code IGNORE}: the rows are dropped at parse, the face stays on the look (DECIDED(slice-neck-offset-zero), USER 2026-12-11:
     * the slice's and the sprint's rows were authored against the chest). {@code CHEST}: the rows were authored against the chest, and the engine now
     * takes the body's turn out of the head, so they are converted at parse to what they did as drawn: neck row plus the root's yaw, pitch and roll.
     */
    public enum NeckRows { OFFSET, IGNORE, CHEST }
    /** {@link #hideItem()} bit: the main hand's item is drawn as empty. */
    public static final int HIDE_MAIN = 1;
    /** {@link #hideItem()} bit: the off hand's item is drawn as empty. */
    public static final int HIDE_OFF = 2;
    // compiled channel table
    private final int n;
    private final int[] jointSlot;
    private final String[] joint, axis;
    private final int[] side;
    private final boolean[] px;
    private final int[] keyStart; // n + 1 offsets into times / vals / eases
    private final double[] times;
    /** 1 / (next key time - this key time) per key, so a sample divides by nothing; 0 on a channel's last key. */
    private final double[] inv;
    /** Keys per channel when every channel is keyed at the same times (channel c's keys start at c * uniformKeys), else 0. */
    private final int uniformKeys;
    private final float[] vals;
    private final byte[] eases;

    private AnimClipDef(String source, Layer layer, AnimMask mask, RigPoseDef.Mode mode, double length, Loop loop, Phase phase,
                        double blendIn, double blendOut, RigPoseDef.View view, String group, List<Marker> markers,
                        FirstPerson firstPerson, int droppedRows, int keyCount, int[] jointSlot, String[] joint, String[] axis,
                        int[] side, boolean[] px, int[] keyStart, double[] times, float[] vals, byte[] eases) {
        this.source = source;
        this.layer = layer;
        this.mask = mask;
        this.mode = mode;
        this.length = length;
        this.loop = loop;
        this.phase = phase;
        this.blendIn = blendIn;
        this.blendOut = blendOut;
        this.view = view;
        this.group = group;
        this.markers = markers;
        this.firstPerson = firstPerson;
        this.droppedRows = droppedRows;
        this.keyCount = keyCount;
        this.n = joint.length;
        this.jointSlot = jointSlot;
        this.joint = joint;
        this.axis = axis;
        this.side = side;
        this.px = px;
        this.keyStart = keyStart;
        this.times = times;
        this.vals = vals;
        this.eases = eases;
        this.inv = new double[times.length];
        for (int c = 0; c < n; c++) {
            for (int k = keyStart[c]; k < keyStart[c + 1] - 1; k++) inv[k] = 1.0 / (times[k + 1] - times[k]);
        }
        int uk = n > 0 ? keyStart[1] - keyStart[0] : 0; // keys per channel when all channels share their key times, else 0
        for (int c = 1; c < n && uk > 0; c++) {
            if (keyStart[c + 1] - keyStart[c] != uk) uk = 0;
            else for (int k = 0; k < uk; k++) if (times[keyStart[c] + k] != times[k]) uk = 0;
        }
        this.uniformKeys = uk;
        int g = 0;
        for (int c = 0; c < n; c++) g |= AnimMask.groupOf(joint[c], side[c]);
        this.groups = g;
    }

    // ---- accessors ----

    public String source() { return source; }
    public Layer layer() { return layer; }
    public AnimMask mask() { return mask; }
    public RigPoseDef.Mode mode() { return mode; }
    /** Length in ticks (fractions allowed), above 0. */
    public double length() { return length; }
    public Loop loop() { return loop; }
    public Phase phase() { return phase; }
    public double blendIn() { return blendIn; }
    public double blendOut() { return blendOut; }
    public RigPoseDef.View view() { return view; }
    /** The clip's group (LANE, spec section 5): as written, else the layer's id. */
    public String group() { return group; }
    public List<Marker> markers() { return markers; }
    /** The first_person block, or null when the file has none. */
    public FirstPerson firstPerson() { return firstPerson; }
    /** lq-406 G1b: the clip's grip channel for a side ({@link #HAND_MAIN} / {@link #HAND_OFF}): pos y = along_px, rot = rot_deg; null when that side has no keys. */
    public AnimHandTrack grip(int side) { return grip == null ? null : grip[side]; }
    /** True when the file has a {@code grip} track on either side. */
    public boolean hasGrip() { return grip != null; }
    /** Rows dropped at parse (each one WARNed); 0 for a clean file. */
    public int droppedRows() { return droppedRows; }
    /** Number of keys in the file. */
    public int keyCount() { return keyCount; }
    /** The groups the rows of the clip actually move ({@link AnimMask#groupOf}, union). */
    public int rowGroups() { return groups; }
    /** True when the clip's root rotations turn about the hip ({@code "root_pivot": "hip"}), false for the feet (default). */
    public boolean rootHip() { return rootHip; }
    /** True when the clip says {@code "body_yaw": "look"}: the drawn body turns toward where the head looks (third person, drawn only). */
    public boolean bodyYawLook() { return bodyYawLook; }
    /**
     * True when the clip says {@code "suppress_swing": true} (lq-344 S3b, a strike clip): while it holds the arm group, vanilla's attack
     * swing is not drawn for that body (third person {@code attackTime} 0, first person swing progress 0, and the local player's
     * attack-strength dip held at full). A swing with no such clip playing keeps vanilla's motion.
     */
    public boolean suppressSwing() { return suppressSwing; }
    /**
     * True when the clip says {@code "mirror_centre": true} (one-pass own body part 4 item 4, USER 2026-12-11: "With the next sprint build"): a clip whose sided rows
     * are written main / off follows the player's handedness, and its CENTRE rows on lateral axes (the trunk's twist and lateral bend, the root's yaw,
     * roll and sideways shift, the head offset's yaw and roll: {@code ResolvedClip#isLateral}) are written for a right-handed player; for a left-handed one
     * they are negated, so the whole clip is the right-handed one mirrored.
     */
    public boolean mirrorCentre() { return mirrorCentre; }
    /**
     * lq-344 S3t (DECIDED(release-signal)): {@code "hide_item": "main" | "off" | "both"} as {@link #HIDE_MAIN} / {@link #HIDE_OFF}
     * bits, 0 when absent. While the clip plays that hand's item is drawn as empty in both views (a thrown item has left the hand).
     * It ends with the clip, or when the hand's drawn stack is no longer the item it held at the clip's start.
     */
    public int hideItem() { return hideItem; }
    /**
     * lq-344 S3t (DECIDED(release-signal)): {@code "suppress_equip": true}: while the clip plays and holds the arm group, vanilla's
     * re-equip dip (the hand dropping out and rising with a changed item, first person) is not started for that hand.
     */
    public boolean suppressEquip() { return suppressEquip; }
    /** How the neck rows read ({@link NeckRows}). */
    public NeckRows neckRows() { return neckRows; }
    /**
     * DECIDED(own-view-follows-head-orientation, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)): {@code "view_follows_head": true}. While this clip plays on the local player in the one-pass own view
     * ({@code own_body_view = c80}), the camera's ORIENTATION is the drawn head's (it tumbles with the head), blended by the clip's head weight; the
     * look solve stands aside by the clip's own ramp ({@code RollView}). Default false: the camera keeps the look.
     */
    public boolean viewFollowsHead() { return viewFollowsHead; }
    private boolean viewFollowsHead; // set once by the parser

    /**
     * DECIDED(roll-root-carries-ground, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)), DECIDED(cycle-root-carries-ground, USER 2026-12-12, It passes): {@code "root_carries_ground": true}. The clip's {@code root.shift_y} row
     * already stands the figure on the ground (its keys were solved with no leg contact), so while it plays the leg ground contact is scaled by
     * {@code 1 - the summed weight of such playbacks} ({@code RigGroundFlag}). Default false: the contact is whole.
     */
    public boolean rootCarriesGround() { return rootCarriesGround; }
    /**
     * PROVISIONAL(idle-is-the-base): {@code "base": true}. A base clip is the BASE of a standing body: it is played by its own pass before every other pose writer (AnimPlayer.onBase),
     * every row an ADD of its difference from rest, and the layer pass skips it. Refused unless the layer is locomotion, the mode set, no {@code add_joints}, no neck rows. Default false.
     */
    public boolean base() { return base; }
    private boolean base; // set once by the parser
    /**
     * DECIDED(backstep-blend-in, USER 2026-12-12 "It passes"): a TELL clip that keeps its own {@code blend_in} (the backstep: 4 ticks, the lead-in) instead of the tell layer's 1-tick snap ({@code "tell_blend_in": true}).
     * Every other tell clip snaps in within 1 tick whatever its blend_in says (CastleLibAnimTests.castlelib_anim_stack_tell_rules).
     */
    public boolean tellBlendIn() { return tellBlendIn; }
    private boolean tellBlendIn; // set once by the parser
    private boolean rootCarriesGround; // set once by the parser

    // ---- engine step 5: parse-only fields (nothing reads them yet) ----

    /** Marker ids that make a clip a blow: such a clip is never entered at a later pose, so an {@code entry} field on one is refused. */
    public static final java.util.Set<String> BLOW_MARKER_IDS = java.util.Set.of("castlelib:contact", "castlelib:commit");

    /** {@code "entry"}: the window (clip ticks) a clip may be entered at; {@code cycle} when written {@code "entry": "cycle"} (the whole clip). */
    public record Entry(double from, double to, boolean cycle) {
    }

    /** A foot's corner that stays on its spot. */
    public enum Corner { HEEL, TOES, FLAT }

    /** One planted span: clip ticks {@code from} to {@code to} (from above to wraps the loop end), the spot in engine px (x right, z forward, body frame at the first tick). */
    public record PlantedSpan(double from, double to, float spotX, float spotZ, Corner corner) {
    }

    /**
     * {@code "planted"}: the spans per foot, in file order (empty list when that foot has none; at least one foot has a span).
     * Two spans of one foot that touch end to start ({@code a.to == b.from}, across the loop seam included) are a re-plant, and the
     * LATER span (the one whose {@code from} is the shared tick) owns the shared tick.
     * A clip mirrored for a left-handed player ({@code mirror_centre}, flipped at resolve time in {@code ResolvedClip}) is NOT mirrored here:
     * whoever uses the field must swap left and right and negate the spot's x (nothing does today; engine step 9 must).
     */
    public record Planted(List<PlantedSpan> left, List<PlantedSpan> right) {
    }

    /** The clip's {@code entry} field, or null when absent. */
    public Entry entry() { return entry; }
    /** The clip's {@code planted} field, or null when absent. */
    public Planted planted() { return planted; }
    private Entry entry; // set once by the parser
    private Planted planted; // set once by the parser

    /**
     * DECIDED(backstep-look, USER 2026-12-12 "It passes"): the joints whose rows are ADDED onto the pose in a clip that is otherwise in {@code set} mode ({@code "add_joints": ["waist"]}): the backstep's three waist
     * rows are deltas from standing and must sit on the posture's own waist rows, while its leg and root rows replace the posture's. Empty for every other clip.
     */
    public boolean addsJoint(String joint) { return addJoints.contains(joint); }
    private java.util.Set<String> addJoints = java.util.Set.of(); // set once by the parser

    /**
     * {@link NeckRows#CHEST} clips: adds to each neck channel's sample (in {@code samples}, after {@link #sample}) the samples of the body channels the
     * neck was authored against (root yaw, pitch, roll), so the neck row becomes the offset on the look that draws what the row drew. Nothing for any
     * other clip. No allocation.
     */
    public void chestNeck(float[] samples) {
        if (neckAdd == null) return;
        for (int c = 0; c < n; c++) {
            int[] add = neckAdd[c];
            if (add == null) continue;
            for (int a : add) samples[c] += samples[a];
        }
    }

    /**
     * PROVISIONAL(dodge-roll-v1): as {@link #chestNeck(float[])}, but each neck row takes on the root AS WRITTEN this frame ({@code yaw}, {@code pitch},
     * {@code roll}, degrees in -180..180, in the clip's sample space), not the raw sample: the head offset and the drawn body then agree, and a root that
     * has turned right over never carries a 360 into the offset. No allocation.
     */
    public void chestNeck(float[] samples, double yaw, double pitch, double roll) {
        if (neckAdd == null) return;
        for (int c = 0; c < n; c++) {
            if (neckAdd[c] == null) continue;
            samples[c] += (float) switch (axis[c]) {
                case "rotation_right" -> yaw;
                case "flexion" -> pitch;
                default -> roll;
            };
        }
    }

    /** True for a CHEST clip that has a neck row taking on the root (the clip's neck sum needs the written root). */
    public boolean chestNeckActive() {
        return neckAdd != null;
    }

    /** Compiles {@link #neckAdd} for a CHEST clip: neck rotation_right takes root yaw, flexion root pitch, lateral_flexion_right root roll (when the mask takes the root). */
    private void compileChest() {
        neckAdd = null;
        if (neckRows != NeckRows.CHEST || (mask.groups() & AnimMask.G_ROOT) == 0) return;
        int[][] add = new int[n][];
        boolean any = false;
        for (int c = 0; c < n; c++) {
            if (!"neck".equals(joint[c])) continue;
            String want = switch (axis[c]) {
                case "rotation_right" -> "yaw";
                case "flexion" -> "pitch";
                case "lateral_flexion_right" -> "roll";
                default -> null;
            };
            if (want == null) continue;
            for (int r = 0; r < n; r++) {
                if ("root".equals(joint[r]) && want.equals(axis[r])) {
                    add[c] = new int[]{r};
                    any = true;
                }
            }
        }
        if (any) neckAdd = add;
    }

    public int channelCount() { return n; }
    /** Slot of the channel's joint in the table's joint order. */
    public int jointSlot(int c) { return jointSlot[c]; }
    public String joint(int c) { return joint[c]; }
    public String axis(int c) { return axis[c]; }
    /** {@link AnimSide} code. */
    public int side(int c) { return side[c]; }
    public boolean px(int c) { return px[c]; }
    public int channelKeys(int c) { return keyStart[c + 1] - keyStart[c]; }
    public double keyTime(int c, int k) { return times[keyStart[c] + k]; }
    public float keyValue(int c, int k) { return vals[keyStart[c] + k]; }
    public Ease keyEase(int c, int k) { return Ease.values()[eases[keyStart[c] + k]]; }

    // ---- playback ----

    /**
     * The clip clock for {@code elapsed} ticks since the start: {@code none} clamps to [0, length], {@code loop} wraps
     * modulo length, {@code hold} clamps (and never ends). No allocation.
     */
    public double clipTime(double elapsed) {
        if (loop == Loop.LOOP) {
            double m = elapsed % length;
            return m < 0 ? m + length : m;
        }
        return elapsed <= 0 ? 0 : Math.min(elapsed, length);
    }

    /** True only for a {@code none} clip whose elapsed time is past its length. */
    public boolean ended(double elapsed) {
        return loop == Loop.NONE && elapsed > length;
    }

    /**
     * Fills {@code out[c]} (c below {@link #channelCount}) with channel c's value at clip time {@code t} (ticks, not
     * clamped here: before a channel's first key and after its last it holds that key's value). No allocation, no string
     * work, no map lookup.
     */
    public void sample(double t, float[] out) {
        if (out.length < n) throw new IllegalArgumentException("out has " + out.length + " slots for " + n + " channels");
        final int k = uniformKeys;
        if (k < 2) {
            for (int c = 0; c < n; c++) out[c] = sampleChannel(c, t);
            return;
        }
        // every channel keyed at the same times (the common case): find the segment once for the whole clip
        final double[] times = this.times;
        final float[] vals = this.vals;
        if (t <= times[0]) {
            for (int c = 0; c < n; c++) out[c] = vals[c * k];
            return;
        }
        if (t >= times[k - 1]) {
            for (int c = 0; c < n; c++) out[c] = vals[c * k + k - 1];
            return;
        }
        int lo = 0, hi = k - 1;
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (times[mid] <= t) lo = mid;
            else hi = mid;
        }
        final double u = (t - times[lo]) * inv[lo];
        for (int c = 0; c < n; c++) out[c] = eval(c * k + lo, c * k, c * k + k - 1, u);
    }

    /** One channel's value at clip time {@code t}: what {@link #sample} puts in {@code out[c]}. No allocation. */
    public float sampleChannel(int c, double t) {
        final double[] times = this.times;
        final int s = keyStart[c], e = keyStart[c + 1] - 1;
        if (t <= times[s]) return vals[s];
        if (t >= times[e]) return vals[e];
        int lo = s, hi = e;
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (times[mid] <= t) lo = mid;
            else hi = mid;
        }
        return eval(lo, s, e, (t - times[lo]) * inv[lo]);
    }

    /** The value {@code u} (0..1) of the way from key {@code lo} to {@code lo + 1} of the channel whose keys are {@code s..e}. */
    private float eval(int lo, int s, int e, double u) {
        final float[] vals = this.vals;
        final int hi = lo + 1;
        final double a = vals[lo], b = vals[hi];
        double f;
        switch (eases[lo]) {
            case 1: // in
                f = u * u;
                break;
            case 2: // out
                f = 1 - (1 - u) * (1 - u);
                break;
            case 3: // in_out: the smoothstep of RigPoseTimeline
                f = u * u * (3 - 2 * u);
                break;
            case 4: // step: the segment holds the leaving key's value
                return (float) a;
            case 5: // smooth: Catmull-Rom through the neighbouring keys (own method: keeps eval small enough for the JIT to inline)
                return smooth(lo, s, e, u, a, b);
            default: // linear
                f = u;
                break;
        }
        return (float) (a + (b - a) * f);
    }

    /**
     * Catmull-Rom through the neighbouring keys of the channel (keys {@code s..e}) for the segment {@code lo} to {@code lo + 1}.
     * End keys are duplicated, except on a {@code loop} clip, which wraps: the neighbour before the first key is the key before
     * the closing key (the key at t = length equals the first), or the last key when the clip has none at length, and the
     * neighbour after the last key is the second key.
     */
    private float smooth(int lo, int s, int e, double u, double a, double b) {
        final float[] vals = this.vals;
        final int hi = lo + 1;
        double p0, p3;
        if (loop == Loop.LOOP) {
            p0 = lo > s ? vals[lo - 1] : times[e] >= length ? vals[e - 1] : vals[e];
            p3 = hi < e ? vals[hi + 1] : vals[s + 1];
        } else {
            p0 = lo > s ? vals[lo - 1] : a;
            p3 = hi < e ? vals[hi + 1] : b;
        }
        return (float) (0.5 * (((-p0 + 3 * a - 3 * b + p3) * u + (2 * p0 - 5 * a + 4 * b - p3)) * u + (-p0 + b)) * u + a);
    }

    // ---- parse ----

    /** {@link #parse(JsonElement, RigJoints, String, boolean, List)} with the strict switch read from the JVM property. */
    public static AnimClipDef parse(JsonElement root, RigJoints joints, String source) {
        return parse(root, joints, source, Boolean.getBoolean(STRICT_PROPERTY), null);
    }

    /**
     * Parses a clip file. Returns null (one WARN naming {@code source} and the field) when the file is refused. Every WARN
     * text is also added to {@code warnings} when it is not null. {@code strict}: a dropped row refuses the file.
     */
    public static AnimClipDef parse(JsonElement root, RigJoints joints, String source, boolean strict, List<String> warnings) {
        Parser p = new Parser(joints, source, strict, warnings);
        try {
            return p.run(root);
        } catch (RuntimeException e) {
            p.warn("refused (" + e.getMessage() + ")");
            return null;
        }
    }

    private static final class Parser {
        final RigJoints joints;
        final String source;
        final boolean strict;
        final List<String> warnings;
        int dropped;

        Parser(RigJoints joints, String source, boolean strict, List<String> warnings) {
            this.joints = joints;
            this.source = source;
            this.strict = strict;
            this.warnings = warnings;
        }

        void warn(String text) {
            String line = "rig clip " + source + ": " + text;
            LOGGER.warn("[castlelib] {}", line);
            if (warnings != null) warnings.add(line);
        }

        AnimClipDef run(JsonElement rootEl) {
            if (rootEl == null || !rootEl.isJsonObject()) throw new IllegalArgumentException("not a JSON object");
            JsonObject o = rootEl.getAsJsonObject();
            if (!o.has("format") || num(o, "format") != 1) throw new IllegalArgumentException("field format: must be 1");
            Layer layer = Layer.of(str(o, "layer", "action"));
            if (layer == null) throw new IllegalArgumentException("field layer: unknown " + o.get("layer"));
            AnimMask mask = AnimMask.of(str(o, "mask", "all"));
            if (mask == null) throw new IllegalArgumentException("field mask: unknown " + o.get("mask"));
            String modeS = str(o, "mode", "set");
            RigPoseDef.Mode mode = "set".equals(modeS) ? RigPoseDef.Mode.SET : "add".equals(modeS) ? RigPoseDef.Mode.ADD : null;
            if (mode == null) throw new IllegalArgumentException("field mode: unknown " + modeS);
            if (!o.has("length")) throw new IllegalArgumentException("field length: missing");
            double length = num(o, "length");
            if (!(length > 0)) throw new IllegalArgumentException("field length: must be above 0");
            if (length > MAX_LENGTH_TICKS) throw new IllegalArgumentException("field length: " + length + " is over the cap of " + MAX_LENGTH_TICKS + " ticks");
            Loop loop = Loop.of(str(o, "loop", "none"));
            if (loop == null) throw new IllegalArgumentException("field loop: unknown " + o.get("loop"));
            Phase phase = phase(o);
            double blendIn = o.has("blend_in") ? num(o, "blend_in") : 0, blendOut = o.has("blend_out") ? num(o, "blend_out") : 0;
            if (blendIn < 0 || blendOut < 0) throw new IllegalArgumentException("field blend_in / blend_out: must not be negative");
            String viewS = str(o, "view", "both");
            RigPoseDef.View view = switch (viewS) {
                case "both" -> RigPoseDef.View.BOTH;
                case "third" -> RigPoseDef.View.THIRD;
                case "first" -> RigPoseDef.View.FIRST;
                default -> throw new IllegalArgumentException("field view: unknown " + viewS);
            };
            String group = o.has("group") ? str(o, "group", layer.id) : layer.id;
            if (group.isEmpty()) throw new IllegalArgumentException("field group: empty");
            String pivotS = str(o, "root_pivot", "feet"); // LANE (part B): the pivot the root's rotations turn about
            if (!"feet".equals(pivotS) && !"hip".equals(pivotS)) throw new IllegalArgumentException("field root_pivot: unknown " + pivotS);
            boolean rootHip = "hip".equals(pivotS);
            boolean bodyYawLook = false; // absent = none; "look" is the only value
            if (o.has("body_yaw")) {
                String byS = str(o, "body_yaw", "");
                if (!"look".equals(byS)) throw new IllegalArgumentException("field body_yaw: unknown " + o.get("body_yaw") + " (only \"look\")");
                bodyYawLook = true;
            }
            boolean suppressSwing = false; // LANE (lq-344 S3b): absent = false; only a JSON boolean is accepted
            if (o.has("suppress_swing")) {
                JsonElement ss = o.get("suppress_swing");
                if (!ss.isJsonPrimitive() || !ss.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("field suppress_swing: not a boolean " + ss);
                suppressSwing = ss.getAsBoolean();
            }
            int hideItem = 0; // LANE (lq-344 S3t): absent = none; "main", "off" or "both"
            if (o.has("hide_item")) {
                JsonElement hi = o.get("hide_item");
                String his = hi.isJsonPrimitive() && hi.getAsJsonPrimitive().isString() ? hi.getAsString() : "";
                switch (his) {
                    case "main" -> hideItem = HIDE_MAIN;
                    case "off" -> hideItem = HIDE_OFF;
                    case "both" -> hideItem = HIDE_MAIN | HIDE_OFF;
                    default -> throw new IllegalArgumentException("field hide_item: unknown " + hi + " (\"main\", \"off\" or \"both\")");
                }
            }
            boolean mirrorCentre = false; // part 4 item 4: absent = false; only a JSON boolean is accepted
            if (o.has("mirror_centre")) {
                JsonElement mc = o.get("mirror_centre");
                if (!mc.isJsonPrimitive() || !mc.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("field mirror_centre: not a boolean " + mc);
                mirrorCentre = mc.getAsBoolean();
            }
            boolean suppressEquip = false; // LANE (lq-344 S3t): absent = false; only a JSON boolean is accepted
            if (o.has("suppress_equip")) {
                JsonElement se = o.get("suppress_equip");
                if (!se.isJsonPrimitive() || !se.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("field suppress_equip: not a boolean " + se);
                suppressEquip = se.getAsBoolean();
            }
            NeckRows neckRows = NeckRows.OFFSET; // PROVISIONAL(head-follows-look): absent = the rows are an offset on the look
            if (o.has("neck_rows")) {
                String nr = str(o, "neck_rows", "offset");
                neckRows = switch (nr) {
                    case "offset" -> NeckRows.OFFSET;
                    case "ignore" -> NeckRows.IGNORE;
                    case "chest" -> NeckRows.CHEST;
                    default -> throw new IllegalArgumentException("field neck_rows: unknown " + nr + " (\"offset\", \"ignore\" or \"chest\")");
                };
            }
            int ignoredNeck = 0;

            if (!o.has("keys") || !o.get("keys").isJsonArray()) throw new IllegalArgumentException("field keys: missing list");
            JsonArray keys = o.getAsJsonArray("keys");
            if (keys.isEmpty()) throw new IllegalArgumentException("field keys: empty");
            if (keys.size() > MAX_KEYS) throw new IllegalArgumentException("field keys: " + keys.size() + " is over the cap of " + MAX_KEYS);

            // key list in file order, then sorted by time
            record RawKey(double t, Ease ease, JsonArray rows, int index) {
            }
            List<RawKey> raw = new ArrayList<>();
            for (int i = 0; i < keys.size(); i++) {
                JsonObject k = keys.get(i).getAsJsonObject();
                double t = num(k, "t");
                if (t < 0 || t > length) throw new IllegalArgumentException("keys[" + i + "].t: " + t + " is outside 0.." + length);
                Ease ease = Ease.of(str(k, "ease", "linear"));
                if (ease == null) throw new IllegalArgumentException("keys[" + i + "].ease: unknown " + k.get("ease"));
                JsonArray rows = k.has("rows") ? k.getAsJsonArray("rows") : new JsonArray();
                raw.add(new RawKey(t, ease, rows, i));
            }
            raw.sort(Comparator.comparingDouble(RawKey::t));
            for (int i = 1; i < raw.size(); i++) {
                if (raw.get(i).t == raw.get(i - 1).t) throw new IllegalArgumentException("keys: two keys at t " + raw.get(i).t);
            }

            Map<String, Chan> channels = new LinkedHashMap<>();
            for (RawKey rk : raw) {
                java.util.Set<String> seen = new java.util.HashSet<>();
                for (int r = 0; r < rk.rows.size(); r++) {
                    String where = "keys[" + rk.index + "].rows[" + r + "]";
                    try {
                        JsonObject row = rk.rows.get(r).getAsJsonObject();
                        String jn = row.get("joint").getAsString(), an = row.get("axis").getAsString();
                        if (neckRows == NeckRows.IGNORE && "neck".equals(jn)) { // the face stays on the look
                            ignoredNeck++;
                            continue;
                        }
                        String sn = row.has("side") && !row.get("side").isJsonNull() ? row.get("side").getAsString().toLowerCase(Locale.ROOT) : "center";
                        if (sn.isEmpty()) sn = "center";
                        int sc = AnimSide.code(sn);
                        String why = problem(jn, an, sn, sc);
                        double v = Double.NaN;
                        if (why == null) {
                            RigJoints.Axis ax = joints.joint(jn).axis(an);
                            if (row.has("deg")) v = row.get("deg").getAsDouble();
                            else if (row.has("px") && ax.px()) v = row.get("px").getAsDouble();
                            else why = row.has("px") ? "px on a degrees axis" : "no deg value";
                        }
                        if (why == null && (Double.isNaN(v) || Double.isInfinite(v))) why = "value is not finite";
                        if (why == null && !seen.add(jn + "|" + an + "|" + sc)) why = "channel named twice in one key";
                        // a row may name its own ease (the key's is the default): the combat slice's ease per joint group
                        Ease rowEase = rk.ease;
                        if (why == null && row.has("ease")) {
                            rowEase = Ease.of(row.get("ease").getAsString());
                            if (rowEase == null) why = "unknown ease " + row.get("ease");
                        }
                        if (why != null) {
                            drop(where, why);
                            continue;
                        }
                        String id = jn + "|" + an + "|" + sc;
                        Chan ch = channels.get(id);
                        if (ch == null) {
                            if (channels.size() >= MAX_CHANNELS)
                                throw new IllegalArgumentException("channels: over the cap of " + MAX_CHANNELS);
                            ch = new Chan(jn, an, sc, joints.joint(jn).axis(an).px());
                            channels.put(id, ch);
                        }
                        ch.add(rk.t, (float) v, rowEase);
                    } catch (IllegalStateException | ClassCastException | NullPointerException | UnsupportedOperationException
                             | NumberFormatException e) {
                        drop(where, e.toString());
                    }
                }
            }
            if (channels.isEmpty()) throw new IllegalArgumentException("no usable row");
            if (ignoredNeck > 0) {
                LOGGER.info("[castlelib] rig clip {}: {} neck row(s) ignored (neck_rows \"ignore\", DECIDED(slice-neck-offset-zero), USER 2026-12-11): the head follows the look, "
                        + "so the face stays on it until the pose files drop these rows", source, ignoredNeck);
            }

            List<Marker> markers = markers(o, length);
            FirstPerson fp = firstPerson(o, length);
            AnimHandTrack[] gripTracks = gripTracks(o, length);

            int n = channels.size(), total = 0;
            for (Chan c : channels.values()) total += c.size;
            int[] slot = new int[n], side = new int[n], start = new int[n + 1];
            String[] jn = new String[n], an = new String[n];
            boolean[] px = new boolean[n];
            double[] times = new double[total];
            float[] vals = new float[total];
            byte[] eases = new byte[total];
            List<String> order = new ArrayList<>(joints.joints().keySet());
            int ci = 0, at = 0;
            for (Chan c : channels.values()) {
                slot[ci] = order.indexOf(c.joint);
                jn[ci] = c.joint;
                an[ci] = c.axis;
                side[ci] = c.side;
                px[ci] = c.px;
                start[ci] = at;
                for (int k = 0; k < c.size; k++, at++) {
                    times[at] = c.t[k];
                    vals[at] = c.v[k];
                    eases[at] = (byte) c.e[k].ordinal();
                }
                ci++;
            }
            start[n] = at;
            AnimClipDef def = new AnimClipDef(source, layer, mask, mode, length, loop, phase, blendIn, blendOut, view, group,
                    List.copyOf(markers), fp, dropped, raw.size(), slot, jn, an, side, px, start, times, vals, eases);
            def.grip = gripTracks;
            def.rootHip = rootHip;
            def.bodyYawLook = bodyYawLook;
            def.suppressSwing = suppressSwing;
            def.mirrorCentre = mirrorCentre;
            def.hideItem = hideItem;
            def.suppressEquip = suppressEquip;
            def.neckRows = neckRows;
            if (o.has("view_follows_head")) {
                JsonElement vf = o.get("view_follows_head");
                if (!vf.isJsonPrimitive() || !vf.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("field view_follows_head: not a boolean " + vf);
                def.viewFollowsHead = vf.getAsBoolean();
            }
            if (o.has("root_carries_ground")) {
                JsonElement rg = o.get("root_carries_ground");
                if (!rg.isJsonPrimitive() || !rg.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("field root_carries_ground: not a boolean " + rg);
                def.rootCarriesGround = rg.getAsBoolean();
            }
            if (o.has("tell_blend_in")) { // DECIDED(backstep-blend-in, USER 2026-12-12 "It passes"): only a JSON boolean
                JsonElement tb = o.get("tell_blend_in");
                if (!tb.isJsonPrimitive() || !tb.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("field tell_blend_in: not a boolean " + tb);
                def.tellBlendIn = tb.getAsBoolean();
            }
            if (o.has("add_joints")) { // DECIDED(backstep-look, USER 2026-12-12 "It passes"): a list of joint ids written in add mode inside a set-mode clip
                JsonElement aj = o.get("add_joints");
                if (!aj.isJsonArray()) throw new IllegalArgumentException("field add_joints: not a list " + aj);
                java.util.Set<String> adds = new java.util.HashSet<>();
                for (JsonElement je : aj.getAsJsonArray()) {
                    String jid = je.isJsonPrimitive() && je.getAsJsonPrimitive().isString() ? je.getAsString() : "";
                    if (joints.joint(jid) == null) throw new IllegalArgumentException("field add_joints: unknown joint " + je);
                    adds.add(jid);
                }
                def.addJoints = java.util.Set.copyOf(adds);
            }
            if (o.has("base")) { // PROVISIONAL(idle-is-the-base): only a JSON boolean; a base clip must be a plain locomotion set clip without head rows (refused in lenient mode too)
                JsonElement bs = o.get("base");
                if (!bs.isJsonPrimitive() || !bs.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("field base: not a boolean " + bs);
                if (bs.getAsBoolean()) {
                    if (layer != Layer.LOCOMOTION) throw new IllegalArgumentException("field base: a base clip is on the locomotion layer (this one is " + layer.id + ")");
                    if (mode != RigPoseDef.Mode.SET) throw new IllegalArgumentException("field base: a base clip is in set mode");
                    if (!def.addJoints.isEmpty()) throw new IllegalArgumentException("field base: a base clip has no add_joints");
                    if ((def.groups & AnimMask.G_HEAD) != 0) throw new IllegalArgumentException("field base: a base clip has no neck or head rows");
                    def.base = true;
                }
            }
            def.entry = entry(o, length, loop, markers);
            def.planted = planted(o, length, loop);
            def.compileChest();
            return def;
        }

        /** {@code entry} (engine step 5): "cycle" or {from, to}; refused on a blow clip. Null when absent. */
        Entry entry(JsonObject o, double length, Loop loop, List<Marker> markers) {
            if (!o.has("entry")) return null;
            // the markers as written in the file, before markers() drops bad ones
            if (o.has("markers") && o.get("markers").isJsonArray()) {
                for (JsonElement me : o.getAsJsonArray("markers")) {
                    if (!me.isJsonObject()) continue;
                    JsonElement idE = me.getAsJsonObject().get("id");
                    if (idE != null && idE.isJsonPrimitive() && idE.getAsJsonPrimitive().isString() && BLOW_MARKER_IDS.contains(idE.getAsString()))
                        throw new IllegalArgumentException("field entry: a blow clip (marker " + idE.getAsString() + ") is never entered at a later pose");
                }
            }
            JsonElement e = o.get("entry");
            if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() && "cycle".equals(e.getAsString())) {
                if (loop != Loop.LOOP) throw new IllegalArgumentException("field entry: \"cycle\" needs a looping clip (loop is " + loop.id + ")");
                return new Entry(0, length, true);
            }
            if (!e.isJsonObject()) throw new IllegalArgumentException("field entry: must be \"cycle\" or {\"from\", \"to\"}: " + e);
            JsonObject w = e.getAsJsonObject();
            if (!w.has("from") || !w.has("to")) throw new IllegalArgumentException("field entry: needs from and to");
            double a, b;
            try {
                a = num(w, "from");
                b = num(w, "to");
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("field entry: " + ex.getMessage());
            }
            if (!(0 <= a && a < b && b <= length)) throw new IllegalArgumentException("field entry: needs 0 <= from < to <= length (" + length + "), got " + a + " to " + b);
            return new Entry(a, b, false);
        }

        /** {@code planted} (engine step 5): spans per foot. Unknown keys inside a span are ignored. Null when absent. */
        Planted planted(JsonObject o, double length, Loop loop) {
            if (!o.has("planted")) return null;
            if (!o.get("planted").isJsonObject()) throw new IllegalArgumentException("field planted: not an object");
            JsonObject po = o.getAsJsonObject("planted");
            for (String k : po.keySet()) {
                if (!"left".equals(k) && !"right".equals(k)) throw new IllegalArgumentException("field planted: unknown key " + k + " (only left and right)");
            }
            List<PlantedSpan> l = plantedSide(po, "left", length, loop), r = plantedSide(po, "right", length, loop);
            if (l.isEmpty() && r.isEmpty()) throw new IllegalArgumentException("field planted: has no spans");
            return new Planted(l, r);
        }

        private List<PlantedSpan> plantedSide(JsonObject po, String foot, double length, Loop loop) {
            if (!po.has(foot)) return List.of();
            if (!po.get(foot).isJsonArray()) throw new IllegalArgumentException("field planted: " + foot + " is not a list");
            List<PlantedSpan> out = new ArrayList<>();
            for (JsonElement se : po.getAsJsonArray(foot)) {
                String where = "field planted: " + foot;
                if (!se.isJsonObject()) throw new IllegalArgumentException(where + ": a span is not an object");
                JsonObject s = se.getAsJsonObject();
                double a, b;
                try {
                    a = num(s, "from");
                    b = num(s, "to");
                } catch (IllegalArgumentException ex) {
                    throw new IllegalArgumentException("field planted: " + foot + " " + ex.getMessage());
                }
                if (a < 0 || a > length || b < 0 || b > length) throw new IllegalArgumentException(where + ": from / to must lie within 0 and " + length);
                if (a == b) throw new IllegalArgumentException(where + ": from equals to");
                if (a > b && loop != Loop.LOOP) throw new IllegalArgumentException(where + ": a span that wraps needs a looping clip (loop is " + loop.id + ")");
                if (a > b && (a == length || b == 0)) throw new IllegalArgumentException(where + ": a span with from at the clip length or to at 0 is a plain span written the long way: write it as a plain span");
                if (!s.has("spot_px") || !s.get("spot_px").isJsonArray() || s.getAsJsonArray("spot_px").size() != 2) throw new IllegalArgumentException(where + ": spot_px must be a list of two numbers");
                float[] sp = new float[2];
                for (int i = 0; i < 2; i++) {
                    JsonElement n = s.getAsJsonArray("spot_px").get(i);
                    if (!n.isJsonPrimitive() || !n.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException(where + ": spot_px must be a list of two numbers");
                    double d = n.getAsDouble();
                    if (Double.isNaN(d) || Double.isInfinite(d)) throw new IllegalArgumentException(where + ": spot_px not finite");
                    sp[i] = (float) d;
                }
                if (!s.has("corner") || !s.get("corner").isJsonPrimitive() || !s.get("corner").getAsJsonPrimitive().isString()) throw new IllegalArgumentException(where + ": corner is required (heel, toes or flat)");
                Corner corner = switch (s.get("corner").getAsString()) {
                    case "heel" -> Corner.HEEL;
                    case "toes" -> Corner.TOES;
                    case "flat" -> Corner.FLAT;
                    default -> throw new IllegalArgumentException(where + ": unknown corner " + s.get("corner") + " (heel, toes or flat)");
                };
                PlantedSpan span = new PlantedSpan(a, b, sp[0], sp[1], corner);
                for (PlantedSpan prev : out) {
                    if (overlaps(prev, span, length)) throw new IllegalArgumentException(where + ": two spans overlap (" + prev.from() + " to " + prev.to() + " and " + a + " to " + b + ")");
                }
                out.add(span);
            }
            return List.copyOf(out);
        }

        /** Whether two spans share more than an end point; a wrapping span covers from..length and 0..to. */
        private static boolean overlaps(PlantedSpan x, PlantedSpan y, double length) {
            double[][] px = pieces(x, length), py = pieces(y, length);
            for (double[] a : px) for (double[] b : py) if (a[0] < b[1] && b[0] < a[1]) return true;
            return false;
        }

        private static double[][] pieces(PlantedSpan s, double length) {
            return s.from() < s.to() ? new double[][] {{s.from(), s.to()}} : new double[][] {{s.from(), length}, {0, s.to()}};
        }

        /** Why a row cannot be used with this table, or null. Sides: {@code RigPoseDef}'s rules plus lead / trail (legs). */
        String problem(String jn, String an, String sn, int sc) {
            RigJoints.Joint j = joints.joint(jn);
            if (j == null) return "unknown joint " + jn;
            if (j.axis(an) == null) return "joint " + jn + " has no axis " + an;
            if (sc < 0) return "unknown side " + sn;
            boolean sidedUse = sc != AnimSide.CENTER;
            if (sidedUse && !j.sided()) return "joint " + jn + " has no side " + sn;
            if (!sidedUse && j.sided()) return "joint " + jn + " needs a side";
            if ((sc == AnimSide.LEAD || sc == AnimSide.TRAIL) && AnimMask.groupOf(jn, sc) != AnimMask.G_LEGS)
                return "side " + sn + " is for legs only";
            return null;
        }

        void drop(String where, String why) {
            if (strict) throw new IllegalArgumentException(where + " (strict mode): " + why);
            dropped++;
            warn(where + " dropped (" + why + ")");
        }

        Phase phase(JsonObject o) {
            String s = str(o, "phase", "time");
            if ("time".equals(s)) return new Phase(PhaseKind.TIME, 0F, null);
            if ("use".equals(s)) return new Phase(PhaseKind.USE, 0F, null);
            if ("distance".equals(s)) {
                if (!o.has("stride_px")) throw new IllegalArgumentException("field stride_px: a distance phase needs it");
                double st = num(o, "stride_px");
                if (!(st > 0)) throw new IllegalArgumentException("field stride_px: must be above 0");
                return new Phase(PhaseKind.DISTANCE, (float) st, null);
            }
            if (s.startsWith("state:")) {
                String id = s.substring(6);
                if (!STATE_ID.matcher(id).matches()) throw new IllegalArgumentException("field phase: bad state id " + id);
                return new Phase(PhaseKind.STATE, 0F, id);
            }
            throw new IllegalArgumentException("field phase: unknown " + s);
        }

        List<Marker> markers(JsonObject o, double length) {
            List<Marker> out = new ArrayList<>();
            if (!o.has("markers")) return out;
            if (!o.get("markers").isJsonArray()) throw new IllegalArgumentException("field markers: not a list");
            JsonArray a = o.getAsJsonArray("markers");
            for (int i = 0; i < a.size(); i++) {
                String where = "markers[" + i + "]";
                try {
                    JsonObject m = a.get(i).getAsJsonObject();
                    double t = num(m, "t");
                    String id = m.get("id").getAsString();
                    String why = t < 0 || t > length ? "t outside 0.." + length : !MARKER_ID.matcher(id).matches() ? "id " + id + " is not namespaced" : null;
                    if (why != null) {
                        drop(where, why);
                        continue;
                    }
                    out.add(new Marker(t, id));
                } catch (IllegalStateException | ClassCastException | NullPointerException | IllegalArgumentException e) {
                    if (strict) throw new IllegalArgumentException(where + " (strict mode): " + e);
                    drop(where, e.toString());
                }
            }
            out.sort(Comparator.comparingDouble(Marker::t));
            return out;
        }

        FirstPerson firstPerson(JsonObject o, double length) {
            if (!o.has("first_person")) return null;
            if (!o.get("first_person").isJsonObject()) throw new IllegalArgumentException("field first_person: not an object");
            JsonObject f = o.getAsJsonObject("first_person");
            List<List<AnimHandTrack.Key>> hand = List.of(new ArrayList<>(), new ArrayList<>());
            boolean big = false;
            if (f.has("hand")) {
                if (!f.get("hand").isJsonArray()) throw new IllegalArgumentException("field first_person.hand: not a list");
                JsonArray a = f.getAsJsonArray("hand");
                for (int i = 0; i < a.size(); i++) {
                    String where = "first_person.hand[" + i + "]";
                    try {
                        JsonObject k = a.get(i).getAsJsonObject();
                        double t = num(k, "t");
                        Ease ease = Ease.of(str(k, "ease", "linear"));
                        if (ease == null) throw new IllegalArgumentException("ease: unknown " + k.get("ease"));
                        if (t < 0 || t > length) throw new IllegalArgumentException("t outside 0.." + length);
                        String sideS = str(k, "side", "");
                        int side = "main".equals(sideS) ? HAND_MAIN : "off".equals(sideS) ? HAND_OFF : -1;
                        if (side < 0) throw new IllegalArgumentException("side: must be \"main\" or \"off\", got " + k.get("side"));
                        float[] pos = vec3(k, "pos_px"), rot = vec3(k, "rot_deg");
                        for (int c = 0; c < 3; c++) big |= Math.abs(pos[c]) > HAND_WARN_PX || Math.abs(rot[c]) > HAND_WARN_DEG;
                        hand.get(side).add(new AnimHandTrack.Key(t, ease, pos[0], pos[1], pos[2], rot[0], rot[1], rot[2]));
                    } catch (IllegalStateException | ClassCastException | NullPointerException | IllegalArgumentException e) {
                        drop(where, e.toString());
                    }
                }
                if (big) warn("first_person.hand: a value over " + (int) HAND_WARN_PX + " px or " + (int) HAND_WARN_DEG + " degrees (kept; check the hand stays on screen)");
            }
            int hide = 0;
            if (f.has("hide")) {
                if (!f.get("hide").isJsonArray()) throw new IllegalArgumentException("field first_person.hide: not a list");
                JsonArray a = f.getAsJsonArray("hide");
                for (int i = 0; i < a.size(); i++) {
                    JsonElement e = a.get(i);
                    String s = e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
                    if ("main".equals(s)) hide |= 1 << HAND_MAIN;
                    else if ("off".equals(s)) hide |= 1 << HAND_OFF;
                    else drop("first_person.hide[" + i + "]", "must be \"main\" or \"off\", got " + e);
                }
            }
            AnimHandTrack[] tracks = new AnimHandTrack[2];
            for (int s = 0; s < 2; s++) {
                if (hand.get(s).isEmpty()) continue;
                hand.get(s).sort(Comparator.comparingDouble(AnimHandTrack.Key::t));
                tracks[s] = new AnimHandTrack(hand.get(s));
            }
            List<Cue> cue = new ArrayList<>();
            if (f.has("cue")) {
                if (!f.get("cue").isJsonArray()) throw new IllegalArgumentException("field first_person.cue: not a list");
                JsonArray a = f.getAsJsonArray("cue");
                for (int i = 0; i < a.size(); i++) {
                    String where = "first_person.cue[" + i + "]";
                    try {
                        JsonObject c = a.get(i).getAsJsonObject();
                        double t = num(c, "t");
                        Ease ease = Ease.of(str(c, "ease", "linear"));
                        if (ease == null) throw new IllegalArgumentException("ease: unknown " + c.get("ease"));
                        if (t < 0 || t > length) throw new IllegalArgumentException("t outside 0.." + length);
                        float push = clamp(c, "push_px", CUE_MAX_PX, where), dip = clamp(c, "dip_px", CUE_MAX_PX, where);
                        float roll = clamp(c, "roll_deg", CUE_MAX_DEG, where);
                        cue.add(new Cue(t, ease, push, dip, roll));
                    } catch (IllegalStateException | ClassCastException | NullPointerException | IllegalArgumentException e) {
                        drop(where, e.toString());
                    }
                }
                cue.sort(Comparator.comparingDouble(Cue::t));
            }
            FirstPerson built = new FirstPerson(tracks[HAND_MAIN], tracks[HAND_OFF], List.copyOf(cue), hide);
            List<String> floating = AnimHandRootCheck.findings(built);
            if (!floating.isEmpty()) warn(floating.get(0) + (floating.size() > 1 ? " (and " + (floating.size() - 1) + " more; see /castlelib anim lint)" : ""));
            return built;
        }

        /**
         * lq-406 G1b, PROVISIONAL(c80-hand-frame) (USER decisions.md:809, :811): the {@code grip} block, the clip's one optional grip channel:
         * keys {@code {t, ease?, side, along_px?, rot_deg?}} added onto the item's hold (along the hold's handle axis, then the rotation in
         * the fist). Same drops as {@code first_person.hand}; one WARN per clip over {@link #GRIP_WARN_PX} px or {@link #GRIP_WARN_DEG}
         * degrees (kept). The accumulator's y slot carries {@code along_px}. A file that still has {@code held} (lq-214 P2b, a free item
         * offset :809 forbids) drops it with one line naming {@code grip}. Null when absent or no key survives.
         */
        AnimHandTrack[] gripTracks(JsonObject o, double length) {
            if (o.has("held")) drop("held", "the item has no offset of its own (USER decisions.md:809): use \"grip\" [{t, ease?, side, along_px, rot_deg}] instead");
            if (!o.has("grip")) return null;
            if (!o.get("grip").isJsonArray()) throw new IllegalArgumentException("field grip: not a list");
            JsonArray a = o.getAsJsonArray("grip");
            List<List<AnimHandTrack.Key>> keys = List.of(new ArrayList<>(), new ArrayList<>());
            boolean big = false;
            for (int i = 0; i < a.size(); i++) {
                String where = "grip[" + i + "]";
                try {
                    JsonObject k = a.get(i).getAsJsonObject();
                    double t = num(k, "t");
                    Ease ease = Ease.of(str(k, "ease", "linear"));
                    if (ease == null) throw new IllegalArgumentException("ease: unknown " + k.get("ease"));
                    if (t < 0 || t > length) throw new IllegalArgumentException("t outside 0.." + length);
                    String sideS = str(k, "side", "");
                    int side = "main".equals(sideS) ? HAND_MAIN : "off".equals(sideS) ? HAND_OFF : -1;
                    if (side < 0) throw new IllegalArgumentException("side: must be \"main\" or \"off\", got " + k.get("side"));
                    float along = k.has("along_px") ? (float) num(k, "along_px") : 0F;
                    float[] rot = vec3(k, "rot_deg");
                    big |= Math.abs(along) > GRIP_WARN_PX;
                    for (int c = 0; c < 3; c++) big |= Math.abs(rot[c]) > GRIP_WARN_DEG;
                    keys.get(side).add(new AnimHandTrack.Key(t, ease, 0F, along, 0F, rot[0], rot[1], rot[2]));
                } catch (IllegalStateException | ClassCastException | NullPointerException | IllegalArgumentException e) {
                    drop(where, e.toString());
                }
            }
            if (big) warn("grip: a value over " + (int) GRIP_WARN_PX + " px along or " + (int) GRIP_WARN_DEG + " degrees (kept; check the item stays in the fist)");
            AnimHandTrack[] tracks = new AnimHandTrack[2];
            boolean any = false;
            for (int s = 0; s < 2; s++) {
                if (keys.get(s).isEmpty()) continue;
                keys.get(s).sort(Comparator.comparingDouble(AnimHandTrack.Key::t));
                tracks[s] = new AnimHandTrack(keys.get(s));
                any = true;
            }
            return any ? tracks : null;
        }

        /** A 3-number list under {@code key} (absent: zeros). */
        float[] vec3(JsonObject k, String key) {
            if (!k.has(key)) return new float[3];
            JsonElement e = k.get(key);
            if (!e.isJsonArray() || e.getAsJsonArray().size() != 3) throw new IllegalArgumentException(key + ": must be a list of 3 numbers");
            float[] r = new float[3];
            for (int c = 0; c < 3; c++) {
                JsonElement x = e.getAsJsonArray().get(c);
                if (!x.isJsonPrimitive() || !x.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException(key + "[" + c + "]: not a number");
                double d = x.getAsDouble();
                if (Double.isNaN(d) || Double.isInfinite(d)) throw new IllegalArgumentException(key + "[" + c + "]: not finite");
                r[c] = (float) d;
            }
            return r;
        }

        float clamp(JsonObject c, String key, float max, String where) {
            if (!c.has(key)) return 0F;
            double v = num(c, key);
            double r = Math.max(-max, Math.min(max, v));
            if (r != v) warn(where + "." + key + " " + v + " clamped to " + r);
            return (float) r;
        }
    }

    /** A channel being built: parallel growing arrays of key time, value and ease. */
    private static final class Chan {
        final String joint, axis;
        final int side;
        final boolean px;
        double[] t = new double[4];
        float[] v = new float[4];
        Ease[] e = new Ease[4];
        int size;

        Chan(String joint, String axis, int side, boolean px) {
            this.joint = joint;
            this.axis = axis;
            this.side = side;
            this.px = px;
        }

        void add(double time, float value, Ease ease) {
            if (size == t.length) {
                t = Arrays.copyOf(t, size * 2);
                v = Arrays.copyOf(v, size * 2);
                e = Arrays.copyOf(e, size * 2);
            }
            t[size] = time;
            v[size] = value;
            e[size] = ease;
            size++;
        }
    }

    private static double num(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException("field " + key + ": must be a number");
        double d = e.getAsDouble();
        if (Double.isNaN(d) || Double.isInfinite(d)) throw new IllegalArgumentException("field " + key + ": not finite");
        return d;
    }

    private static String str(JsonObject o, String key, String dflt) {
        if (!o.has(key)) return dflt;
        JsonElement e = o.get(key);
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("field " + key + ": must be a string");
        return e.getAsString();
    }

    // ---- pose files as clips ----

    private static volatile RigJoints bundled;

    /** {@link #fromPose(RigPoseDef, RigJoints)} against the table inside the jar (loaded once). */
    public static AnimClipDef fromPose(RigPoseDef pose) {
        RigJoints j = bundled;
        if (j == null) bundled = j = RigJoints.loadBundled();
        return fromPose(pose, j);
    }

    /**
     * A pose file as a one-key clip: key at t 0 holding the pose's rows, layer {@code action}, mask = the union of the
     * rows' groups, {@code loop: hold}, mode and view from the pose, length 1 tick (a hold never ends). The pose's body
     * yaw, item aim, free foot and mirror flag are not carried (batch 0 keeps {@code RigPoses} for those).
     */
    public static AnimClipDef fromPose(RigPoseDef pose, RigJoints joints) {
        List<RigPoseDef.Row> rows = pose.rows();
        Map<String, Chan> channels = new LinkedHashMap<>();
        int groups = 0;
        for (RigPoseDef.Row r : rows) {
            int sc = AnimSide.code(r.side());
            RigJoints.Joint j = joints.joint(r.joint());
            if (j == null || j.axis(r.axis()) == null || sc < 0) throw new IllegalArgumentException("pose row " + r + " does not fit the table");
            String id = r.joint() + "|" + r.axis() + "|" + sc;
            Chan c = channels.get(id);
            if (c == null) {
                c = new Chan(r.joint(), r.axis(), sc, j.axis(r.axis()).px());
                channels.put(id, c);
            }
            if (c.size == 0) c.add(0, (float) r.deg(), Ease.LINEAR);
            else c.v[0] = (float) r.deg(); // a row named twice: the later one wins, as the pose applies them in order
            groups |= AnimMask.groupOf(r.joint(), sc);
        }
        AnimMask mask = null;
        for (AnimMask m : AnimMask.values()) {
            if (m.groups() == groups) {
                mask = m;
                break;
            }
        }
        if (mask == null) mask = maskCovering(groups);
        int n = channels.size();
        int[] slot = new int[n], side = new int[n], start = new int[n + 1];
        String[] jn = new String[n], an = new String[n];
        boolean[] px = new boolean[n];
        double[] times = new double[n];
        float[] vals = new float[n];
        byte[] eases = new byte[n];
        List<String> order = new ArrayList<>(joints.joints().keySet());
        int i = 0;
        for (Chan c : channels.values()) {
            slot[i] = order.indexOf(c.joint);
            jn[i] = c.joint;
            an[i] = c.axis;
            side[i] = c.side;
            px[i] = c.px;
            start[i] = i;
            vals[i] = c.v[0];
            i++;
        }
        start[n] = n;
        return new AnimClipDef("pose", Layer.ACTION, mask, pose.mode(), 1, Loop.HOLD, new Phase(PhaseKind.TIME, 0F, null), 0, 0,
                pose.view(), Layer.ACTION.id, List.of(), null, 0, 1, slot, jn, an, side, px, start, times, vals, eases);
    }

    /** The smallest named mask holding all of {@code groups} (a pose on neck and a leg is not any one named mask). */
    private static AnimMask maskCovering(int groups) {
        AnimMask best = AnimMask.ALL;
        for (AnimMask m : AnimMask.values()) {
            if ((m.groups() & groups) == groups && Integer.bitCount(m.groups()) < Integer.bitCount(best.groups())) best = m;
        }
        return best;
    }
}
