package dev.movingcastle.castlelib.client.rig;

import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * PROVISIONAL(c80-hand-frame) (lq-406 G1 part a, USER decisions.md:809 and :811): the held item is a bone of the skeleton, a fixed hold
 * composed off the hand frame. This is the one place that composition lives; pure (JOML only) so the headless tests reach it.
 *
 * <p>It is vanilla's {@code ItemInHandLayer.renderArmWithItem} (NeoForge 21.1 sources :55-74) after {@code translateToHand}: the hand
 * segment's frame ({@link RigPose#handFrame}, none when the arm is straight), {@code rotX -90}, {@code rotY 180},
 * {@code translate(+-1/16, 0.125, -0.625)}, then the {@link #IDENTITY hold} (a per-item fixed offset in the fist; identity in this part,
 * no joint). The third person draws the item through vanilla's own lines of this and multiplies the hold at the same place; the own view
 * under {@code c80} ({@code AnimOwnArmDraw}) composes it with {@link #local}, so the item sits in the fist the same way in both.
 * Client thread only; callers pass their own scratch matrices.
 */
public final class RigHold {
    /** The per-item hold, applied after the grip translate. PROVISIONAL(c80-hand-frame): identity until the holds are authored. */
    public static final Matrix4f IDENTITY = new Matrix4f();

    /**
     * PROVISIONAL(shield-block-pose) (lq-406 G3b, brief castle-lib-g3b-shield-block-face; USER decisions.md:808, :818): the third-person blocking arm
     * of a forearm-held item (the strapped shield), in degrees for the LEFT arm as fitted ({@code xRot, yRot, zRot} of the arm part and the elbow
     * hinge's flexion, bend_x): shoulder flexed forward 32 and turned inward 75 (internal rotation, table -80..90), abducted 37, elbow flexed 85
     * (table -5..145). Result in the body's frame (fit on the shipped hold and the carry display): the forearm runs across the chest, 8 degrees off
     * level, pointing to the body's middle line (x -0.96), the plate's outer face 15 degrees off the body's facing, the forearm 1 px into the torso
     * front at most. The right arm mirrors yRot and zRot. One pose, no tween.
     */
    public static final float[] BLOCK_ARM_DEG = {-32F, 75F, -37F, -85F};

    private static final Matrix4f SCRATCH = new Matrix4f();
    private static final float RIGHT_ANGLE = (float) Math.toRadians(90.0);
    private static final float HALF_TURN = (float) Math.toRadians(180.0);

    private RigHold() {
    }

    /** True when {@code hold} is the identity (nothing to multiply). */
    public static boolean isIdentity(Matrix4f hold) {
        return hold == null || (hold.properties() & Matrix4f.PROPERTY_IDENTITY) != 0 || hold.equals(IDENTITY, 1e-7F);
    }

    /**
     * lq-406 G1b: the clip grip channel's delta in the item's frame, after the hold: {@code translate(handle x alongPx / 16) x rotate(q)}.
     * The slide runs along the hold's handle axis only; the rotation turns the item in the fist. Written into {@code out}.
     */
    public static Matrix4f grip(Matrix4f out, RigHolds.Hold hold, float alongPx, Quaternionf q) {
        float[] h = hold.handle();
        float s = alongPx / 16F;
        out.identity().translate(h[0] * s, h[1] * s, h[2] * s).rotate(q);
        // combat meshes stage A: an entry with fist_px turns in the hand's frame about the fist (the delta wrapped in the hold's
        // inverse and the hold, fist shift left out), so a lean written for the frame's axes leans the mesh about its grip
        if (hold.leansInFrame()) {
            SCRATCH.set(out);
            out.set(hold.lean0Inv()).mul(SCRATCH).mul(hold.lean0());
        }
        return out;
    }

    /**
     * Sets {@code out} to the item's frame relative to the arm part's frame (what {@code translateToHand} leaves on the pose stack):
     * {@code hand x rotX(-90) x rotY(180) x translate(+-1/16, 0.125, -0.625) x hold}.
     *
     * @param hand the hand segment's frame ({@link RigPose#handFrame}), or null for a straight arm
     * @param left true for the left arm (the grip translate mirrors)
     * @param hold the fixed per-item hold, or null for none
     */
    public static Matrix4f local(Matrix4f out, Matrix4f hand, boolean left, Matrix4f hold) {
        if (hand == null) out.identity();
        else out.set(hand);
        out.rotateX(-RIGHT_ANGLE).rotateY(HALF_TURN).translate((left ? -1F : 1F) / 16F, 0.125F, -0.625F);
        if (!isIdentity(hold)) out.mul(hold);
        return out;
    }

    /** {@code out = armPart x local(...)}: the item's frame from the arm part's frame in whatever space that is given in. */
    public static Matrix4f compose(Matrix4f out, Matrix4f armPart, Matrix4f hand, boolean left, Matrix4f hold) {
        out.set(armPart);
        if (hand != null) out.mul(hand);
        out.rotateX(-RIGHT_ANGLE).rotateY(HALF_TURN).translate((left ? -1F : 1F) / 16F, 0.125F, -0.625F);
        if (!isIdentity(hold)) out.mul(hold);
        return out;
    }
}
