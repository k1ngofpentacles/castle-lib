package dev.movingcastle.castlelib.rig.anim;

/**
 * lq-214 P2: the weighted sum of the playing clips' hand offsets for one side (pure; the draw side is
 * {@code client.anim.AnimFirstPersonHand}). The accumulator is {@code acc[0..2]} position px and {@code acc[3..6]} a quaternion.
 * Each clip adds {@code weight x position} and multiplies in its rotation turned by the weight (a slerp from identity), in the
 * order the clips are added. A side with no clip stays at zero and identity.
 */
public final class AnimHandMath {
    public static final int ACC = 7;

    private AnimHandMath() {
    }

    private static final float[] IDENTITY = {0, 0, 0, 1};

    public static void clear(float[] acc) {
        acc[0] = acc[1] = acc[2] = 0;
        acc[3] = acc[4] = acc[5] = 0;
        acc[6] = 1;
    }

    /** Adds the track at clip time {@code t} with {@code weight} (clamped to 0..1); {@code tmp} is a 7-float scratch array. */
    public static void accumulate(AnimHandTrack track, double t, double weight, float[] acc, float[] tmp) {
        if (track == null || !(weight > 0)) return;
        float w = (float) Math.min(1.0, weight);
        track.sample(t, tmp);
        acc[0] += w * tmp[0];
        acc[1] += w * tmp[1];
        acc[2] += w * tmp[2];
        // rotation: slerp(identity, q, w), then acc = acc * that
        AnimHandTrack.slerp(IDENTITY, 0, tmp, 3, w, tmp, 3);
        float ax = acc[3], ay = acc[4], az = acc[5], aw = acc[6];
        float bx = tmp[3], by = tmp[4], bz = tmp[5], bw = tmp[6];
        acc[3] = aw * bx + ax * bw + ay * bz - az * by;
        acc[4] = aw * by - ax * bz + ay * bw + az * bx;
        acc[5] = aw * bz + ax * by - ay * bx + az * bw;
        acc[6] = aw * bw - ax * bx - ay * by - az * bz;
    }

    /**
     * lq-214 P2c, the left-arm mirror rule: both tracks (first_person.hand and held) are authored for the right arm; on the left arm
     * the x position and the y and z rotations are negated (the quaternion's y and z components, which is the same as negating the
     * y and z Euler angles of {@code Rz Ry Rx}). Vanilla does the same for its left-hand item transforms
     * ({@code ItemTransform.apply} with {@code leftHand}). Mirrors an accumulator, or one sampled key, in place.
     */
    public static void mirrorLeft(float[] acc) {
        acc[0] = -acc[0];
        acc[4] = -acc[4];
        acc[5] = -acc[5];
    }

    /** True when the accumulator is the zero offset (nothing to apply). */
    public static boolean isIdentity(float[] acc) {
        return acc[0] == 0 && acc[1] == 0 && acc[2] == 0 && acc[3] == 0 && acc[4] == 0 && acc[5] == 0 && acc[6] >= 0.9999999F;
    }
}
