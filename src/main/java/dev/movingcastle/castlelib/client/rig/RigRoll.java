package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;

import java.util.List;

/**
 * Twist chain A1 (spec {@code docs/design/castle-lib-twist-chain.md} 4.1): the {@code roll} channel of the shoulder and the
 * hip. A part's angles apply as {@code Rz Ry Rx}; on a raised limb {@code yRot} therefore swings the limb about the
 * vertical. Roll turns it about ITS OWN length instead: {@code R' = Rz Ry Rx x Ry(roll)}, written back as angles with
 * {@link RigWaistFollow#toEuler}. Pure (no Minecraft classes); render thread only (scratch arrays are shared).
 *
 * <p>The cap: the socket-relative twist that {@link RigSeats} splits out ({@code Q = socket^T R}, {@link RigSeatMath#split})
 * stays inside the roll axis limits whatever mix of {@code yRot} and roll made it. Right-multiplying by {@code Ry} adds to
 * the twist and leaves the swing alone, so the cap is exact: the roll is shortened so that {@code twist + roll} stays in
 * range (it is never turned past what it already was the other way).
 */
public final class RigRoll {
    private static final double[] M = new double[9], Q = new double[9], R = new double[9], SPLIT = new double[4];
    private static final float[] EULER = new float[3];
    private static long entered;

    private RigRoll() {
    }

    /** Times {@link #apply} ran (tests: zero roll must never enter). */
    public static long entered() {
        return entered;
    }

    /** Channel-space (radians) limits of the roll axis per base part; NaN = none. */
    public record Limits(RigJoints joints, float[] lo, float[] hi) {
    }

    private static volatile Limits cache;

    public static Limits limits(RigJoints joints) {
        Limits l = cache;
        if (l != null && l.joints == joints) return l;
        float[] lo = new float[RigHingeTable.PARTS.length], hi = new float[lo.length];
        java.util.Arrays.fill(lo, Float.NaN);
        java.util.Arrays.fill(hi, Float.NaN);
        for (RigJoints.Joint j : joints.joints().values()) {
            RigJoints.Axis axis = null;
            for (RigJoints.Axis a : j.axes()) {
                if (a.channel() == RigJoints.Channel.ROLL) axis = a;
            }
            if (axis == null) continue;
            for (var e : j.parts().entrySet()) {
                List<String> names = e.getValue();
                for (String n : names) {
                    int p = RigHingeTable.partIndex(n);
                    if (p < 0) continue;
                    float a = axis.toChannel(e.getKey(), axis.min()), b = axis.toChannel(e.getKey(), axis.max());
                    lo[p] = Math.min(a, b);
                    hi[p] = Math.max(a, b);
                    break;
                }
            }
        }
        l = new Limits(joints, lo, hi);
        cache = l;
        return l;
    }

    /**
     * Rolls one part. {@code ang} = {xRot, yRot, zRot} radians, in and out; {@code roll} the channel value (radians);
     * {@code socket} the row-major rotation the limb hangs from (null = identity); {@code lo}/{@code hi} the channel-space
     * twist limits (NaN = no cap). Returns the roll actually applied (after the cap).
     */
    public static float apply(float[] ang, float roll, double[] socket, float lo, float hi) {
        entered++;
        RigWaistFollow.toMatrix(ang[0], ang[1], ang[2], M);
        float r = roll;
        if (!Float.isNaN(lo) && !Float.isNaN(hi)) {
            double tw0 = twist(socket);
            if (roll > 0F) r = (float) Math.max(0.0, Math.min(roll, hi - tw0));
            else r = (float) Math.min(0.0, Math.max(roll, lo - tw0));
        }
        double c = Math.cos(r), s = Math.sin(r);
        // R = M x Ry(r), Ry = [c 0 s; 0 1 0; -s 0 c]
        for (int row = 0; row < 3; row++) {
            double a0 = M[row * 3], a1 = M[row * 3 + 1], a2 = M[row * 3 + 2];
            R[row * 3] = a0 * c - a2 * s;
            R[row * 3 + 1] = a1;
            R[row * 3 + 2] = a0 * s + a2 * c;
        }
        RigWaistFollow.toEuler(R, ang[0], ang[1], ang[2], EULER);
        ang[0] = EULER[0];
        ang[1] = EULER[1];
        ang[2] = EULER[2];
        return r;
    }

    /** The twist (about the limb's y) of {@code socket^T M}, radians. */
    private static double twist(double[] socket) {
        if (socket == null) {
            System.arraycopy(M, 0, Q, 0, 9);
        } else {
            for (int r = 0; r < 3; r++) {
                for (int c = 0; c < 3; c++) {
                    Q[r * 3 + c] = socket[r] * M[c] + socket[3 + r] * M[3 + c] + socket[6 + r] * M[6 + c];
                }
            }
        }
        RigSeatMath.split(Q, SPLIT);
        return SPLIT[3];
    }
}
