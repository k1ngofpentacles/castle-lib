package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.RigShoulderGlide;

/**
 * Twist chain C: the shoulder slides with the arm. Pure (no Minecraft classes), over {@link RigChannels}, so the headless
 * tests drive it exactly as {@link RigPoseEvent} does. For each arm a Castle Lib source posed this frame (a write to its
 * {@code shoulder.flexion} or {@code abduction} channel, bit set in {@code written}) it writes the glide of
 * {@link RigShoulderGlide} unless a source wrote {@code shoulder.glide} (that source wins, only that axis), and adds the
 * raise's lift on top of the arm's elevation (a source's shrug keeps its value), the total capped at 1.5 px. An arm no
 * source posed (vanilla idle, walking, other mods) is never touched.
 */
public final class RigGlideCoupling {
    private static final int RIGHT_ARM = 2, LEFT_ARM = 3; // RigHingeTable.PARTS indices

    private RigGlideCoupling() {
    }

    public static void apply(RigJoints joints, RigChannels c, long written) {
        if (written == 0L || joints == null) return;
        RigJoints.Joint sh = joints.joint("shoulder");
        if (sh == null) return;
        RigJoints.Axis glide = sh.axis("glide"), elev = sh.axis("elevation");
        if (glide == null || glide.channel() != RigJoints.Channel.SHIFT_Z) return;
        for (int p = RIGHT_ARM; p <= LEFT_ARM; p++) {
            long posed = RigPoseLimits.bit(p, RigJoints.Channel.X_ROT) | RigPoseLimits.bit(p, RigJoints.Channel.Z_ROT);
            if ((written & posed) == 0L) continue;
            boolean glideSource = (written & RigPoseLimits.bit(p, RigJoints.Channel.SHIFT_Z)) != 0L;
            boolean shrugSource = (written & RigPoseLimits.bit(p, RigJoints.Channel.SHIFT_Y)) != 0L;
            String side = p == RIGHT_ARM ? RigJoints.RIGHT : RigJoints.LEFT;
            double flex = RigPoseMath.read(joints, c, "shoulder", "flexion", side);
            double abd = RigPoseMath.read(joints, c, "shoulder", "abduction", side);
            if (!glideSource) { // a source's own glide cancels only the forward/back coupling
                double g = RigPoseMath.clampSet(glide, RigShoulderGlide.glide(flex, abd));
                if (g != 0.0) c.channel(p, RigJoints.Channel.SHIFT_Z, -1, glide.toChannel(side, g));
            }
            if (elev == null) continue;
            // a source's shrug keeps its value; the raise's lift is added on top, the total capped at 1.5 px
            double shrug = shrugSource ? elev.fromChannel(side, c.channel(p, RigJoints.Channel.SHIFT_Y, -1)) : 0.0;
            double up = RigShoulderGlide.up(flex, abd);
            if (up <= 1e-6) continue;
            double total = RigPoseMath.clampSet(elev, RigShoulderGlide.cappedTotal(shrug, up));
            c.channel(p, RigJoints.Channel.SHIFT_Y, -1, elev.toChannel(side, total));
        }
    }
}
