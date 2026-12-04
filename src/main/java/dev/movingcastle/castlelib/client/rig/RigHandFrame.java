package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.math.RigChain;
import dev.movingcastle.castlelib.rig.math.RigMath;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Rig P2: the hand segment's frame for the held item. After {@code translateToHand} the pose stack sits in the arm
 * part's frame (block units); multiplying it by {@link #compose}'s matrix moves that frame with the hand segment (elbow
 * bend, wrist bend, and the forearm pronation, which turns the hand piece at the wrist), the same transform {@link RigMath#deform} gives the hand's vertices. Pure (JOML only);
 * one instance holds scratch, so one thread per instance (the render thread).
 */
public final class RigHandFrame {
    private final float[] m16 = new float[16];
    private final float[] work = new float[RigMath.WORK_SIZE];
    private final Quaternionf q = new Quaternionf();
    private final Vector3f g = new Vector3f();

    /**
     * Writes the correction to {@code out}, or returns false (and leaves {@code out} alone) when the arm is straight.
     *
     * @param hinges      the arm part's hinge array (root-out triples), or null
     * @param slimShiftPx the x shift PlayerModel.translateToHand adds to the pivot before translateAndRotate (slim arms:
     *                    +0.5 right, -0.5 left; else 0), in px of the parent frame
     * @param xRot        the part's angles at the time of translateToHand (the slim shift is undone in the part frame)
     */
    public boolean compose(RigChain chain, float[] hinges, float slimShiftPx, float xRot, float yRot, float zRot,
                           Matrix4f out) {
        if (chain == null) return false;
        return composeSegment(chain, hinges, chain.hingeCount(), slimShiftPx, xRot, yRot, zRot, out);
    }

    /**
     * Rig lq-47: {@link #compose} for the frame of chain segment {@code segment} (0 = root, 1 = the forearm of an arm,
     * {@code hingeCount()} = the hand), same space and conventions: only the hinges root-side of that segment act, so
     * {@code composeSegment(.., 2, ..)} = {@code composeSegment(.., 1, ..)} x the wrist hinge's transform (also in block
     * units, conjugated by the same slim shift). Returns false (and leaves {@code out} alone) when those hinges are all
     * straight. {@code segment} above {@code hingeCount()} is taken as {@code hingeCount()}.
     */
    public boolean composeSegment(RigChain chain, float[] hinges, int segment, float slimShiftPx, float xRot, float yRot,
                                  float zRot, Matrix4f out) {
        if (chain == null || hinges == null || segment <= 0) return false;
        int n = Math.min(segment, chain.hingeCount());
        if (straight(hinges, n)) return false;
        RigMath.farFrame(chain, n, hinges, m16, work);
        out.set(m16);
        // px to block units: the part draws px / 16, so the frame's translation scales by 1 / 16
        out.m30(out.m30() / 16F).m31(out.m31() / 16F).m32(out.m32() / 16F);
        if (slimShiftPx != 0F) {
            // the slim shift moved the pivot in the parent frame: in the part frame it is R^-1 * shift
            q.rotationZYX(zRot, yRot, xRot).transformInverse(g.set(slimShiftPx / 16F, 0F, 0F));
            out.translate(g.x, g.y, g.z).translateLocal(-g.x, -g.y, -g.z);
        }
        return true;
    }

    private static boolean straight(float[] hinges, int n) {
        for (int i = 0; i < 3 * n && i < hinges.length; i++) {
            if (Math.abs(hinges[i]) >= RigMath.EPSILON) return false;
        }
        return true;
    }

    /** {@link #composeSegment} into a column-major float[16] (tests; reflection-friendly). */
    public boolean composeSegment(RigChain chain, float[] hinges, int segment, float slimShiftPx, float xRot, float yRot,
                                  float zRot, float[] out16) {
        Matrix4f m = new Matrix4f();
        boolean bent = composeSegment(chain, hinges, segment, slimShiftPx, xRot, yRot, zRot, m);
        m.get(out16);
        return bent;
    }

    /** {@link #compose} into a column-major float[16] (tests; reflection-friendly). */
    public boolean compose(RigChain chain, float[] hinges, float slimShiftPx, float xRot, float yRot, float zRot,
                           float[] out16) {
        Matrix4f m = new Matrix4f();
        boolean bent = compose(chain, hinges, slimShiftPx, xRot, yRot, zRot, m);
        m.get(out16);
        return bent;
    }
}
