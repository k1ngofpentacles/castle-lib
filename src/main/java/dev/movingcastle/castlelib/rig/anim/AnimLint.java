package dev.movingcastle.castlelib.rig.anim;

import dev.movingcastle.castlelib.rig.RigJoints;

import java.util.ArrayList;
import java.util.List;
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
                if (v < a.min() || v > a.max()) {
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
        return out;
    }

    private static boolean isBigJoint(String joint) {
        return "shoulder".equals(joint) || "hip".equals(joint);
    }

    private static String describe(AnimClipDef clip, int c) {
        return clip.joint(c) + " " + clip.axis(c) + " " + AnimSide.name(clip.side(c));
    }
}
