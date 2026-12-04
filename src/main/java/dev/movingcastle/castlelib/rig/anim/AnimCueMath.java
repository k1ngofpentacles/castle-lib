package dev.movingcastle.castlelib.rig.anim;

import java.util.List;

/**
 * Animation batch 0 part D: the first-person eye motion's arithmetic (pure, loads on any side; the draw side is
 * {@code client.anim.AnimViewCue}). A cue track is evaluated at a clip time, weighted, summed over clips, clamped and scaled.
 */
public final class AnimCueMath {
    /** Hard caps on the sum, same as the per-key caps at parse (px, degrees). */
    public static final float MAX_PX = AnimClipDef.CUE_MAX_PX, MAX_DEG = AnimClipDef.CUE_MAX_DEG;

    private AnimCueMath() {
    }

    /**
     * One cue track at clip time {@code t}: keys hold their value outside the first and last key; {@code step} holds the leaving key.
     * Adds {@code weight x value} into {@code out[push, dip, roll]}.
     */
    public static void accumulate(List<AnimClipDef.Cue> cue, double t, double weight, float[] out) {
        int n = cue.size();
        if (n == 0 || weight <= 0) return;
        AnimClipDef.Cue a = cue.get(0);
        float push = a.pushPx(), dip = a.dipPx(), roll = a.rollDeg();
        if (t > a.t()) {
            for (int i = 0; i < n; i++) {
                AnimClipDef.Cue k = cue.get(i);
                if (t < k.t()) break;
                push = k.pushPx();
                dip = k.dipPx();
                roll = k.rollDeg();
                if (i + 1 < n && t < cue.get(i + 1).t()) {
                    AnimClipDef.Cue b = cue.get(i + 1);
                    double f = ease(k.ease(), (t - k.t()) / (b.t() - k.t()));
                    push = (float) (k.pushPx() + (b.pushPx() - k.pushPx()) * f);
                    dip = (float) (k.dipPx() + (b.dipPx() - k.dipPx()) * f);
                    roll = (float) (k.rollDeg() + (b.rollDeg() - k.rollDeg()) * f);
                    break;
                }
            }
        }
        out[0] += (float) (weight * push);
        out[1] += (float) (weight * dip);
        out[2] += (float) (weight * roll);
    }

    /** The segment shape: {@code smooth} has no neighbours here and reads as {@code in_out}; {@code step} holds the leaving key. */
    public static double ease(AnimClipDef.Ease e, double u) {
        switch (e) {
            case IN:
                return u * u;
            case OUT:
                return 1 - (1 - u) * (1 - u);
            case IN_OUT:
            case SMOOTH:
                return u * u * (3 - 2 * u);
            case STEP:
                return 0;
            default:
                return u;
        }
    }

    /** Clamps the summed {@code sum[push, dip, roll]} (2 px, 2 px, 1.5 degrees) and scales it by the Distortion Effects option (0..1), in place. */
    public static void finish(float[] sum, double effectScale) {
        double s = Math.max(0, Math.min(1, effectScale));
        sum[0] = (float) (Math.max(-MAX_PX, Math.min(MAX_PX, sum[0])) * s);
        sum[1] = (float) (Math.max(-MAX_PX, Math.min(MAX_PX, sum[1])) * s);
        sum[2] = (float) (Math.max(-MAX_DEG, Math.min(MAX_DEG, sum[2])) * s);
    }
}
