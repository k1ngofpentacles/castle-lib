package dev.movingcastle.castlelib.client.anim;

import dev.movingcastle.castlelib.client.rig.RigChannels;
import dev.movingcastle.castlelib.client.rig.RigPoseMath;
import dev.movingcastle.castlelib.rig.RigLean;
import dev.movingcastle.castlelib.rig.RigPoseTimeline;
import dev.movingcastle.castlelib.rig.anim.AnimMask;

/**
 * Canon T4 part A, PROVISIONAL(anatomical-lean) (USER decisions.md:1011-1013): what the look-down lean writes into the pose channels, pure (no
 * Minecraft class) so a headless test drives the very code the renderer runs ({@code RigLookLean.onPose}).
 *
 * <p>The rows of {@code canon/lean_standing.json} sampled at the look pitch ({@link RigLean}): the root (shifts and pitch), the waist (through its
 * spread), the hips, knees and ankles are written with set semantics (the rows are exact canon values; an add would go through {@code SoftLimit}, as
 * the sneak layer found). The neck row is not written as such: the head's own rotation is vanilla's look (the part's {@code xRot}), so the head
 * takes an offset on it, {@code neck row + waist row - look} (= minus the root's pitch, since root, waist and neck rows add up to the look), and the
 * look solve then holds the head against the world look: the chest turns 30 and the neck 60 at a straight-down look. The shoulder rows are not
 * written: the arms keep their world angle by {@code RigLookLean.arms} (the chest's total turn, the very number of the shoulder row).
 */
public final class LeanPoseWriter {
    private static final int BODY = AnimMask.G_ROOT | AnimMask.G_TRUNK | AnimMask.G_LEGS;

    /** The weight the last {@link #write} gave the root pitch row (a set row: 1; 0 when nothing was written); read by RigLookLean for the head's add-back. */
    private static double rootWeight;
    /** The set weight of the lean's body rows. */
    public static final double ROW_WEIGHT = 1.0;

    private LeanPoseWriter() {
    }

    /** The weight the last {@link #write} gave the root pitch row (client thread). */
    public static double lastRootWeight() {
        return rootWeight;
    }

    /**
     * Writes the lean at look {@code lookDeg} (down) into {@code out}, every row scaled by {@code scale} (1 standing). Nothing is written at or below
     * {@link RigLean#START_DEG}. Returns the chest's total forward turn as written (root pitch plus waist flexion), degrees.
     */
    public static double write(RigChannels out, ResolvedClip.Entries en, float lookDeg, float scale) {
        rootWeight = 0.0;
        if (!(lookDeg > RigLean.START_DEG) || scale <= 0F) return 0.0;
        double tilt = 0.0;
        float neckRow = RigLean.neck(lookDeg), waistRow = RigLean.waistFlexion(lookDeg), rootRow = RigLean.rootPitch(lookDeg);
        double headOffset = scale == 1F ? neckRow + waistRow - lookDeg : -rootRow * scale;
        var clip = RigLean.clip();
        for (int i = 0; i < en.n; i++) {
            int group = en.group[i];
            int c = en.chan[i];
            if ((group & BODY) != 0) {
                double v = clip.value(c, lookDeg) * scale;
                double cur = RigPoseMath.readResolved(out, en.axis[i], en.side[i], en.part[i], en.channel[i], en.hinge[i]);
                RigPoseMath.applyResolved(out, en.axis[i], en.side[i], en.part[i], en.channel[i], en.hinge[i], RigPoseTimeline.blendSet(cur, ROW_WEIGHT, v), false);
                if (RigLean.isRootPitch(c)) rootWeight = ROW_WEIGHT; // only a written root pitch row is the lean's own (triage engine6-base row 4)
                if (RigLean.isRootPitch(c) || RigLean.isWaistFlexion(c)) {
                    tilt += RigPoseMath.readResolved(out, en.axis[i], en.side[i], en.part[i], en.channel[i], en.hinge[i]);
                }
            } else if (group == AnimMask.G_HEAD && RigLean.isNeckFlexion(c)) {
                RigPoseMath.applyResolved(out, en.axis[i], en.side[i], en.part[i], en.channel[i], en.hinge[i], RigPoseTimeline.blendAdd(1.0, headOffset), true);
            }
        }
        return tilt;
    }
}
