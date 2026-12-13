package dev.movingcastle.castlelib.client.anim;

import dev.movingcastle.castlelib.client.rig.RigChannels;
import dev.movingcastle.castlelib.client.rig.RigPoseMath;
import dev.movingcastle.castlelib.rig.RigPoseTimeline;
import dev.movingcastle.castlelib.rig.SneakGait;
import dev.movingcastle.castlelib.rig.anim.AnimMask;

/**
 * Canon T4 part B fix round, PROVISIONAL(sneak-walk): what the sneak layer writes into the pose channels, pure (no Minecraft class) so a headless
 * test drives the very code the renderer runs ({@link SneakWalk#onPose}).
 *
 * <p><b>Set, not add.</b> The rows are the Blender export's exact canon values, so the body rows (root, trunk, legs) are written with set semantics
 * ({@link RigPoseTimeline#blendSet}, a hard clamp to the table range), not as an added offset: an add goes through {@code SoftLimit}, which eases every
 * value within 12 degrees (or 12 px; the root's 4 px back limit) of its limit, and that bent the clip: the ankle at its 30 degree ceiling came out at
 * 27, the root's back shift 2.41 px at 2.15, with the figure's feet no longer where the clip put them. The head row stays an offset on the look.
 */
public final class SneakPoseWriter {
    private static final int BODY = AnimMask.G_ROOT | AnimMask.G_TRUNK | AnimMask.G_LEGS;

    /** The weight the last {@link #write} gave the root pitch row (0 when it wrote none); read by SneakWalk for the head's add-back. Client thread. */
    private static double rootWeight;

    private SneakPoseWriter() {
    }

    /** The weight the last {@link #write} gave the root pitch row (0 when none was written). */
    public static double lastRootWeight() {
        return rootWeight;
    }

    /**
     * PROVISIONAL(idle-is-the-base): the pitch the sneak itself put on the root, to add back to the head's offset. A set row at weight {@code s} keeps {@code 1 - s}
     * of what was below it (the idle's root pitch), so the sneak's own share is {@code after - (1 - s) * before}; with nothing below ({@code before} 0) that is
     * today's {@code after - before}. Pure.
     */
    public static double addBack(double after, double before, double s) {
        return after - (1.0 - s) * before;
    }

    /**
     * Writes the sneak pose of {@code w} (0..1) into {@code out}: the gait's body rows at clip time {@code ticks} and {@code amount}, and the neck row as an
     * offset on the look (the row plus the waist flexion row: the rig's look solve already takes the waist's share out, so the offset is about the root
     * pitch alone). {@code out} must also take root writes ({@link RigPoseMath.RootAcc}). Returns the trunk's forward tilt in degrees as written (root
     * pitch plus waist flexion), for the arms that keep their world angle.
     */
    public static double write(RigChannels out, ResolvedClip.Entries en, SneakGait gait, double ticks, double amount, double w) {
        double tilt = 0;
        rootWeight = 0.0;
        for (int i = 0; i < en.n; i++) {
            int group = en.group[i];
            int c = en.chan[i];
            if ((group & BODY) != 0) {
                if (c == gait.rootPitchChannel()) rootWeight = w; // only a written root pitch row is the sneak's own
                double v = gait.value(c, ticks, amount);
                double cur = RigPoseMath.readResolved(out, en.axis[i], en.side[i], en.part[i], en.channel[i], en.hinge[i]);
                RigPoseMath.applyResolved(out, en.axis[i], en.side[i], en.part[i], en.channel[i], en.hinge[i], RigPoseTimeline.blendSet(cur, w, v), false);
                if (c == gait.rootPitchChannel() || c == gait.waistFlexionChannel()) {
                    tilt += RigPoseMath.readResolved(out, en.axis[i], en.side[i], en.part[i], en.channel[i], en.hinge[i]);
                }
            } else if (group == AnimMask.G_HEAD) {
                double v = gait.value(c, ticks, amount) + gait.value(gait.waistFlexionChannel(), ticks, amount);
                RigPoseMath.applyResolved(out, en.axis[i], en.side[i], en.part[i], en.channel[i], en.hinge[i], RigPoseTimeline.blendAdd(w, v), true);
            }
        }
        return tilt;
    }
}
