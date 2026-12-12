package dev.movingcastle.castlelib.rig.anim;

import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.math.RigFigureMath;
import dev.movingcastle.castlelib.rig.math.RigRootMath;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * The clip lint (animation batch 0 part A, design castle-lib-anim-batch0 section 1): warn only, one text per finding,
 * never a refusal. Pure; not on the render path (it allocates).
 *
 * <p>Unfrozen before Castle Lib animation 1.0: names may change.
 */
public final class AnimLint {
    /** A shoulder or hip pair moving more than this on two axes inside one segment is flagged (UNVERIFIED in game). */
    public static final double SEGMENT_DEG = 90.0;
    /** A {@code tell} clip's first contact or tell_peak marker under this many ticks from t 0 is flagged. */
    public static final double MIN_TELL_TICKS = 2.0;
    /** PROVISIONAL(dodge-roll-v1): a free (root rotation) key past this many degrees either way is flagged. */
    public static final double FREE_WARN_DEG = 720.0;

    private AnimLint() {
    }

    public static List<String> check(AnimClipDef clip, RigJoints joints) {
        List<String> out = new ArrayList<>();
        int n = clip.channelCount();
        // 1 and 4: a value outside its axis range; a root shift outside the table's range (the hitbox rule)
        for (int c = 0; c < n; c++) {
            RigJoints.Joint j = joints.joint(clip.joint(c));
            RigJoints.Axis a = j == null ? null : j.axis(clip.axis(c));
            if (a == null) continue;
            boolean rootShift = a.channel().isRoot() && a.px();
            for (int k = 0; k < clip.channelKeys(c); k++) {
                float v = clip.keyValue(c, k);
                if (a.free()) { // PROVISIONAL(dodge-roll-v1): a free axis (the root's rotations) may be keyed unwrapped; warn only past two full turns
                    if (Math.abs(v) > FREE_WARN_DEG) {
                        out.add(describe(clip, c) + ": value " + v + " at t " + clip.keyTime(c, k) + " is past +-" + FREE_WARN_DEG
                                + " degrees (a free axis may turn, but more than two full turns is probably a typo)");
                    }
                } else if (v < a.min() || v > a.max()) {
                    out.add(describe(clip, c) + (rootShift ? ": root shift " : ": value ") + v + " at t " + clip.keyTime(c, k)
                            + " is outside the table's range " + a.min() + ".." + a.max()
                            + (rootShift ? " (the hitbox rule keeps the body inside its box)" : ""));
                }
            }
        }
        // 2: a shoulder or hip channel pair moving more than 90 degrees on two axes inside one segment
        TreeSet<Double> times = new TreeSet<>();
        for (int c = 0; c < n; c++) {
            if (!isBigJoint(clip.joint(c))) continue;
            for (int k = 0; k < clip.channelKeys(c); k++) times.add(clip.keyTime(c, k));
        }
        if (times.size() > 1) {
            float[] va = new float[n], vb = new float[n];
            Double prev = null;
            for (Double t : times) {
                if (prev != null) {
                    clip.sample(prev, va);
                    clip.sample(t, vb);
                    for (int c = 0; c < n; c++) {
                        if (!isBigJoint(clip.joint(c)) || clip.px(c) || Math.abs(vb[c] - va[c]) <= SEGMENT_DEG) continue;
                        for (int d = c + 1; d < n; d++) {
                            if (clip.joint(d).equals(clip.joint(c)) && clip.side(d) == clip.side(c) && !clip.px(d)
                                    && Math.abs(vb[d] - va[d]) > SEGMENT_DEG) {
                                out.add(clip.joint(c) + " " + AnimSide.name(clip.side(c)) + ": " + clip.axis(c) + " and " + clip.axis(d)
                                        + " both move more than " + (int) SEGMENT_DEG + " degrees between t " + prev + " and t " + t
                                        + " (add a middle key: a straight blend passes through shapes no joint takes)");
                            }
                        }
                    }
                }
                prev = t;
            }
        }
        // 3: a tell clip whose first contact or tell_peak marker is under 2 ticks from t 0
        if (clip.layer() == AnimClipDef.Layer.TELL) {
            for (AnimClipDef.Marker m : clip.markers()) {
                if (m.id().equals("castlelib:contact") || m.id().equals("castlelib:tell_peak")) {
                    if (m.t() < MIN_TELL_TICKS) {
                        out.add("tell clip: first " + m.id() + " marker at t " + m.t() + " leaves under " + (int) MIN_TELL_TICKS
                                + " ticks to read the tell");
                    }
                    break; // markers are sorted: the first one decides
                }
            }
        }
        // 5: a row outside the groups of the clip's declared mask (the mask is a filter: such a row never applies).
        // right / left / both on an arm count as both arms here (the entity's handedness is not known).
        for (int c = 0; c < n; c++) {
            int g = AnimMask.groupOf(clip.joint(c), clip.side(c));
            if (g != 0 && (g & clip.mask().groups()) == 0) {
                out.add(describe(clip, c) + ": the row is outside the clip's mask '" + clip.mask().id + "' and will not be applied");
            }
        }
        // 6 (lq-214 P2): a first_person.hand key that leaves the arm's root on screen (the arm would float, USER decisions.md:735)
        out.addAll(AnimHandRootCheck.findings(clip.firstPerson()));
        // 7 (lq-376, USER decisions.md:751): a root lift over 2 px that does not bring a sunk, turned-over body back to the floor
        out.addAll(liftFindings(clip, joints));
        return out;
    }

    /** A turned body's lowest point may be at most this many px above the ground after the lift (USER decisions.md:751). */
    public static final double FLOOR_TOLERANCE_PX = 2.0;

    /**
     * Check 7: the clip's root lift against the "lift to floor only" rule. Samples the clip at every key time of any row and every
     * half tick between; where the lift is over {@link RigRootMath#TOLERANCE_PX}: a level body (root pitch and roll under 45 degrees)
     * is told the game holds it to +2 px; a turned body is told when its lowest point, after the lift the game would draw, is more than
     * {@link #FLOOR_TOLERANCE_PX} above the ground ({@link RigFigureMath}: flat cubes, main = right, off = left, lead = right, trail = left).
     * One finding per run of offending samples, naming the worst one. Python twin: tools/rig/lift_lint.py.
     */
    static List<String> liftFindings(AnimClipDef clip, RigJoints joints) {
        List<String> out = new ArrayList<>();
        int n = clip.channelCount(), iy = -1, ip = -1, ir = -1, iw = -1;
        double lo = Double.POSITIVE_INFINITY, hi = Double.NEGATIVE_INFINITY;
        for (int c = 0; c < n; c++) {
            if ("root".equals(clip.joint(c))) {
                switch (clip.axis(c)) {
                    case "shift_y" -> iy = c;
                    case "pitch" -> ip = c;
                    case "roll" -> ir = c;
                    case "yaw" -> iw = c;
                    default -> { }
                }
            }
            for (int k = 0; k < clip.channelKeys(c); k++) {
                lo = Math.min(lo, clip.keyTime(c, k));
                hi = Math.max(hi, clip.keyTime(c, k));
            }
        }
        if (iy < 0) return out;
        float[] v = new float[n];
        TreeSet<Double> times = new TreeSet<>();
        for (int c = 0; c < n; c++) for (int k = 0; k < clip.channelKeys(c); k++) times.add(clip.keyTime(c, k));
        for (long h = (long) Math.ceil(lo * 2); h / 2.0 <= hi; h++) times.add(h / 2.0);
        boolean runTurned = false, inRun = false;
        double startT = 0, endT = 0, worstT = 0, worstLift = 0, worstHeight = 0, worstScore = -1;
        for (double t : times) {
            clip.sample(t, v);
            double lift = v[iy], pitch = ip < 0 ? 0 : v[ip], roll = ir < 0 ? 0 : v[ir], yaw = iw < 0 ? 0 : v[iw];
            boolean bad = false, turned = RigRootMath.isTurned((float) pitch, (float) roll);
            double height = 0, score = 0;
            if (lift > RigRootMath.TOLERANCE_PX + 1e-4) {
                if (!turned) {
                    bad = true;
                    score = lift;
                } else {
                    double drawn = RigRootMath.clampY((float) lift, (float) pitch, (float) roll);
                    height = RigFigureMath.GROUND_Y_PX - RigFigureMath.lowest(joints, rows(clip, joints, v), clip.rootHip(), yaw, pitch, roll, drawn);
                    bad = height > FLOOR_TOLERANCE_PX + 1e-4;
                    score = height;
                }
            }
            if (inRun && (!bad || turned != runTurned)) {
                out.add(liftText(runTurned, startT, endT, worstT, worstLift, worstHeight));
                inRun = false;
            }
            if (!bad) continue;
            if (!inRun) {
                inRun = true;
                runTurned = turned;
                startT = t;
                worstScore = -1;
            }
            endT = t;
            if (score > worstScore) {
                worstScore = score;
                worstT = t;
                worstLift = lift;
                worstHeight = height;
            }
        }
        if (inRun) out.add(liftText(runTurned, startT, endT, worstT, worstLift, worstHeight));
        return out;
    }

    private static String liftText(boolean turned, double from, double to, double at, double lift, double height) {
        String span = to > from ? " (offending from t " + from + " to t " + to + ")" : "";
        if (!turned) {
            return "root shift " + lift + " px at t " + at + span + ": the game holds a level body (root pitch and roll under "
                    + (int) RigRootMath.TURNED_DEG + " degrees) to +" + (int) RigRootMath.TOLERANCE_PX + " px";
        }
        return "root shift " + lift + " px at t " + at + span + " leaves the figure's lowest point " + String.format(Locale.ROOT, "%.2f", height)
                + " px above the ground (over " + (int) FLOOR_TOLERANCE_PX + " px): a lift may only bring a sunk body back to the floor";
    }

    /** The clip's non-root channels at one sample as figure rows (sides: main and lead = right, off and trail = left, both = both). */
    private static Map<String, Double> rows(AnimClipDef clip, RigJoints joints, float[] v) {
        Map<String, Double> rows = new HashMap<>();
        for (int c = 0; c < clip.channelCount(); c++) {
            if ("root".equals(clip.joint(c))) continue;
            switch (clip.side(c)) {
                case AnimSide.RIGHT, AnimSide.MAIN, AnimSide.LEAD -> put(rows, clip, c, "right", v);
                case AnimSide.LEFT, AnimSide.OFF, AnimSide.TRAIL -> put(rows, clip, c, "left", v);
                case AnimSide.BOTH -> {
                    put(rows, clip, c, "right", v);
                    put(rows, clip, c, "left", v);
                }
                default -> put(rows, clip, c, "center", v);
            }
        }
        return rows;
    }

    private static void put(Map<String, Double> rows, AnimClipDef clip, int c, String side, float[] v) {
        rows.put(RigFigureMath.key(clip.joint(c), clip.axis(c), side), (double) v[c]);
    }

    private static boolean isBigJoint(String joint) {
        return "shoulder".equals(joint) || "hip".equals(joint);
    }

    private static String describe(AnimClipDef clip, int c) {
        return clip.joint(c) + " " + clip.axis(c) + " " + AnimSide.name(clip.side(c));
    }
}
