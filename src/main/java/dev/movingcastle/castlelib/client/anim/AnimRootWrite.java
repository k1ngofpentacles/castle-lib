package dev.movingcastle.castlelib.client.anim;

import dev.movingcastle.castlelib.client.rig.RigPoseMath;
import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.RigPoseTimeline;
import dev.movingcastle.castlelib.rig.anim.AnimMask;
import dev.movingcastle.castlelib.rig.anim.AnimStack;
import dev.movingcastle.castlelib.rig.math.RigRootTurn;

/**
 * PROVISIONAL(dodge-roll-v1): the root's three rotation rows of one playback written as ONE rotation (set mode: the clip's rotation slerped in by its weight
 * over what earlier writers left; add mode: composed after it), the Euler triple nearest the last frame's, each angle in -180..180. A row the clip lacks keeps
 * the current value (set) or adds nothing (add). Moved out of {@code AnimPlayer} unchanged (castle-lib 0.9.7.2 key-yaw step) so the head keys' turn replay
 * ({@link SliceKeyTurn}, PROVISIONAL(keys-beyond-stance)) runs the very write the engine runs. Pure (no Minecraft classes); client thread (static scratch).
 */
public final class AnimRootWrite {
    static final int ROOT_YAW_I = RigPoseMath.rootIndex(RigJoints.Channel.ROOT_YAW);
    private static final int ARMS = AnimMask.G_MAIN_ARM | AnimMask.G_OFF_ARM;
    private static final double[] CUR = new double[3], TGT = new double[3], OUT = new double[3];
    /** The last {@link #scan}'s sign and mirror flip of each of the three root rotation channels. */
    static final double[] SIGN = new double[3];
    static final boolean[] FLIP = new boolean[3];
    private static final boolean[] HAS = new boolean[3];

    private AnimRootWrite() {
    }

    /** True for the root's three rotation channels. */
    public static boolean rootTurn(RigJoints.Channel ch) {
        return ch == RigJoints.Channel.ROOT_YAW || ch == RigJoints.Channel.ROOT_PITCH || ch == RigJoints.Channel.ROOT_ROLL;
    }

    private static int kind(RigJoints.Channel ch) {
        return ch == RigJoints.Channel.ROOT_YAW ? 0 : ch == RigJoints.Channel.ROOT_PITCH ? 1 : 2;
    }

    /** The clip's own rows' sign and mirror flip for each of the three root rotation channels (a row the clip lacks keeps sign 1, no flip). */
    static void scan(ResolvedClip.Entries en) {
        for (int k = 0; k < 3; k++) {
            SIGN[k] = 1;
            FLIP[k] = false;
        }
        for (int i = 0; i < en.n; i++) {
            if (!rootTurn(en.channel[i])) continue;
            int k = kind(en.channel[i]);
            SIGN[k] = en.axis[i].sign();
            FLIP[k] = en.flip[i];
        }
    }

    /** The root rotation channel {@code k} as the angle the joint table gives (degrees, -180..180), with the last {@link #scan}'s sign. */
    static double rootDeg(RigPoseMath.RootAcc e, int k) {
        return RigRootTurn.wrap(SIGN[k] * Math.toDegrees(e.root(ROOT_YAW_I + k)));
    }

    /**
     * One playback's root rotation write into {@code e}: {@code sample} the clip's sampled channels, {@code weight} its weight per group (bit index),
     * {@code t} the per-entity, per-view writer (the triple it remembers). Returns false when no row was written (none, or every one at weight 0).
     */
    public static boolean write(RigPoseMath.RootAcc e, ResolvedClip.Entries en, float[] sample, double[] weight, boolean fp, boolean wholeBody, boolean add,
                                boolean offset, int tell, RigRootTurn t) {
        scan(en);
        boolean any = false;
        double w = 0;
        for (int k = 0; k < 3; k++) HAS[k] = false;
        for (int i = 0; i < en.n; i++) {
            if (!rootTurn(en.channel[i])) continue;
            int group = en.group[i];
            if (fp && !wholeBody && (group & ARMS) == 0) continue;
            double wi = weight[Integer.numberOfTrailingZeros(group)];
            if (wi <= 0) continue;
            int k = kind(en.channel[i]);
            double v = en.flip[i] ? -sample[en.chan[i]] : sample[en.chan[i]];
            if (add) {
                double d = RigPoseTimeline.blendAdd(wi, v);
                if (offset && en.angle[i]) d = AnimStack.capOffset((float) d, (tell & group) != 0);
                TGT[k] = d;
            } else {
                TGT[k] = v;
            }
            HAS[k] = true;
            any = true;
            if (wi > w) w = wi;
        }
        if (!any) return false;
        for (int k = 0; k < 3; k++) {
            CUR[k] = rootDeg(e, k);
            if (!HAS[k]) TGT[k] = add ? 0 : CUR[k];
        }
        if (add) t.add(CUR[0], CUR[1], CUR[2], TGT[0], TGT[1], TGT[2], OUT);
        else t.set(CUR[0], CUR[1], CUR[2], TGT[0], TGT[1], TGT[2], w, OUT);
        for (int k = 0; k < 3; k++) e.root(ROOT_YAW_I + k, (float) Math.toRadians(SIGN[k] * OUT[k]));
        return true;
    }
}
