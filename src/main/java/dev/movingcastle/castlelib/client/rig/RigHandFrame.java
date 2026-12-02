package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.math.RigChain;
import dev.movingcastle.castlelib.rig.math.RigMath;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Rig P2: the hand segment's frame for the held item. After {@code translateToHand} the pose stack sits in the arm
 * part's frame (block units); multiplying it by {@link #compose}'s matrix moves that frame with the hand segment (elbow
 * bend, forearm twist, wrist), the same transform {@link RigMath#deform} gives the hand's vertices. Pure (JOML only);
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
        if (chain == null || hinges == null || RigMath.isStraight(chain, hinges)) return false;
        RigMath.farFrame(chain, chain.hingeCount(), hinges, m16, work);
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

    /** {@link #compose} into a column-major float[16] (tests; reflection-friendly). */
    public boolean compose(RigChain chain, float[] hinges, float slimShiftPx, float xRot, float yRot, float zRot,
                           float[] out16) {
        Matrix4f m = new Matrix4f();
        boolean bent = compose(chain, hinges, slimShiftPx, xRot, yRot, zRot, m);
        m.get(out16);
        return bent;
    }
}
