package dev.movingcastle.castlelib.rig.anim;

import dev.movingcastle.castlelib.rig.RigPoseDef;
import dev.movingcastle.castlelib.rig.RigPoseTimeline;

/**
 * Canon motions M1: the headless twin of {@code AnimPlayer}'s mixing step for one channel (pure, so tests and benches build
 * channel traces without a client), plus the snap measure. It follows {@code AnimPlayer.play}: playbacks bottom to top
 * (locomotion, gesture, action, tell, offset), a {@code set} clip blends toward its sample from what is below
 * ({@link RigPoseTimeline#setDelta}), an {@code add} clip, the offset layer or a set-mode clip's {@code add_joints} joint adds weight x value; the offset-layer cap on tell-held
 * groups is left out (it only clamps a delta). The real player stays the source of truth; this mirror serves the measurements.
 */
public final class AnimMix {
    /** The engine's write order, bottom to top (AnimPlayer.onPose and the key turn's replay, SliceKeyTurn, use this one array). Do not modify. */
    public static final AnimClipDef.Layer[] ORDER = {AnimClipDef.Layer.LOCOMOTION, AnimClipDef.Layer.GESTURE, AnimClipDef.Layer.ACTION,
            AnimClipDef.Layer.TELL, AnimClipDef.Layer.OFFSET};

    private AnimMix() {
    }

    /**
     * THE rule for whether a row ADDS onto what is below (one copy; the engine's {@code AnimPlayer.play} and {@link #value} both call it): a clip on the offset layer, a clip in
     * add mode, or a row of a joint the clip lists in {@code add_joints} (DECIDED(backstep-look, USER 2026-12-12 "It passes")) adds; every other row sets. Pure.
     */
    public static boolean adds(boolean offsetLayer, RigPoseDef.Mode mode, boolean addsJoint) {
        return offsetLayer || mode == RigPoseDef.Mode.ADD || addsJoint;
    }

    /**
     * The value of one channel (clip channel named by joint, axis and {@link AnimSide} code, in group {@code groupBit}) at
     * {@code now}, starting from {@code base} (what vanilla would show). The caller has called {@code stack.update(now)}.
     */
    public static double value(AnimStack stack, double now, String joint, String axis, int side, int groupBit, double base) {
        double cur = base;
        // PROVISIONAL(idle-is-the-base): the base playbacks first, each an add of w * (v - rest), rest 0 here (the twin has no vanilla arm bob), as AnimPlayer.onBase
        int locos = stack.count(AnimClipDef.Layer.LOCOMOTION);
        for (int i = 0; i < locos; i++) {
            AnimStack.Playback p = stack.get(AnimClipDef.Layer.LOCOMOTION, i);
            if (!p.def.base()) continue;
            double w = p.weight(groupBit, now);
            int c = w > 0 ? channelOf(p.def, joint, axis, side) : -1;
            if (c >= 0) cur += RigPoseTimeline.blendAdd(w, p.def.sampleChannel(c, p.clipTime(now)) - 0.0);
        }
        for (AnimClipDef.Layer layer : ORDER) {
            int count = stack.count(layer);
            for (int i = 0; i < count; i++) {
                AnimStack.Playback p = stack.get(layer, i);
                if (p.def.base()) continue;
                double w = p.weight(groupBit, now);
                if (w <= 0) continue;
                AnimClipDef def = p.def;
                int c = -1;
                for (int k = 0; k < def.channelCount(); k++) {
                    if (def.side(k) == side && def.joint(k).equals(joint) && def.axis(k).equals(axis)) {
                        c = k;
                        break;
                    }
                }
                if (c < 0) continue;
                double v = def.sampleChannel(c, p.clipTime(now));
                // as AnimPlayer.play: a set-mode clip's add_joints rows (DECIDED(backstep-look, USER 2026-12-12 "It passes")) add onto what is below, per entry
                boolean add = adds(layer == AnimClipDef.Layer.OFFSET, def.mode(), def.addsJoint(joint));
                cur += add ? RigPoseTimeline.blendAdd(w, v) : RigPoseTimeline.setDelta(cur, w, v);
            }
        }
        return cur;
    }

    private static int channelOf(AnimClipDef def, String joint, String axis, int side) {
        for (int k = 0; k < def.channelCount(); k++) {
            if (def.side(k) == side && def.joint(k).equals(joint) && def.axis(k).equals(axis)) return k;
        }
        return -1;
    }

    /**
     * The snap measure: the largest per-sample change in angular velocity of a channel trace sampled at {@code hz}, in deg/s^2.
     * Velocity {@code v[i] = (x[i+1] - x[i]) * hz} (deg/s); the measure is {@code max |v[i+1] - v[i]| * hz}. A velocity jump
     * (a kink) shows as a spike.
     */
    public static double snap(double[] trace, int n, double hz) {
        return snap(trace, 0, n, hz);
    }

    /** {@link #snap(double[], int, double)} over the samples {@code from} (inclusive) to {@code to} (exclusive) only: a window around a handover. */
    public static double snap(double[] trace, int from, int to, double hz) {
        double worst = 0;
        for (int i = Math.max(0, from); i + 2 < to; i++) {
            double v0 = (trace[i + 1] - trace[i]) * hz, v1 = (trace[i + 2] - trace[i + 1]) * hz;
            worst = Math.max(worst, Math.abs(v1 - v0) * hz);
        }
        return worst;
    }
}
