package dev.movingcastle.castlelib.client.rig;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * lq-406b, PROVISIONAL(fp-body-fov) and PROVISIONAL(c80-grip): the own arm drawn with the held item under the {@code c80} own body
 * view. Pure (JOML only) so the headless tests reach it; the draw is {@code AnimOwnArmDraw}.
 *
 * <p>PROVISIONAL(c80-hand-frame) (lq-406 G1a, USER decisions.md:809): the order is reversed. The arm is placed here (the grip is the arm's
 * pose) and the item is composed off the arm's hand frame ({@link RigHold}); the item no longer has a move of its own (lq-406d's
 * {@code item_*} fields are retired).
 *
 * <p>The chain is vanilla's {@code ItemInHandRenderer.renderPlayerArm} (NeoForge 21.1 sources :241-266) with its swing terms left out
 * (the held item's own swing already moved the frame the chain starts from): vanilla puts the empty arm at
 * {@code (f*0.64, -0.6, -0.72)} while the item's anchor is {@code applyItemArmTransform}'s {@code (f*0.56, -0.52, -0.72)} (:441), so the
 * arm's rest place is the anchor plus {@code (f*0.08, -0.08, 0)}; the grip then moves it, then the rest of vanilla's chain (Y 45,
 * translate, Z 120, X 200, Y -135, translate 5.6) puts the model's pivot where vanilla draws it. {@code f} is +1 for the right arm.
 */
public final class RigOwnArm {
    private static final float PX = 1F / 16F;
    /** Vanilla's arm rest place minus the item anchor: 0.64 - 0.56 and -0.6 - -0.52 (blocks). */
    public static final float REST_RIGHT = 0.08F, REST_DOWN = 0.08F;
    /** The item anchor vanilla draws a held item from, idle (applyItemArmTransform, equip 0). */
    public static final float ANCHOR_X = 0.56F, ANCHOR_Y = -0.52F, ANCHOR_Z = -0.72F;
    /** The arm model's pivot x for the wide (Steve) arm, model pixels; the shoulder end of the box is at pivot y - 2 = 0. */
    public static final float PIVOT_X_PX = 5F;
    /** The arm box is 12 model pixels long; its hand end is at model y 12 (pivot y 2 + box 10). */
    public static final float HAND_Y_PX = 12F;

    private RigOwnArm() {
    }

    /** The switch: the own arm is drawn with an item only under c80, and only for a hand that holds something. */
    public static boolean drawsArm(dev.movingcastle.castlelib.rig.anim.AnimBodyView.OwnView view, boolean stackEmpty) {
        return view == dev.movingcastle.castlelib.rig.anim.AnimBodyView.OwnView.C80 && !stackEmpty;
    }

    /**
     * Sets {@code out} to the matrix to multiply onto the pose stack at the item's anchor before the arm model is rendered.
     *
     * @param f +1 right arm, -1 left arm (the left mirrors the right)
     */
    public static Matrix4f chain(Matrix4f out, int f, RigHandFov.Grip g) {
        return out.identity()
                .translate(f * REST_RIGHT, -REST_DOWN, 0F)
                .translate((float) (f * g.right()) * PX, (float) -g.down() * PX, (float) -g.depth() * PX)
                // PROVISIONAL(shield-block-pose) (lq-406 G3b): yaw (view up axis, mirrored like the roll) and pitch (view right axis, not mirrored: a mirror in x leaves it), before the roll
                .rotateY((float) Math.toRadians(f * g.yaw()))
                .rotateX((float) Math.toRadians(g.pitch()))
                .rotateZ((float) Math.toRadians(f * g.roll()))
                .rotateY((float) Math.toRadians(f * 45.0))
                .translate(f * -1F, 3.6F, 3.5F)
                .rotateZ((float) Math.toRadians(f * 120.0))
                .rotateX((float) Math.toRadians(200.0))
                .rotateY((float) Math.toRadians(f * -135.0))
                .translate(f * 5.6F, 0F, 0F);
    }

    /**
     * lq-406 G5a3, PROVISIONAL(own-view-carry-pose) (USER decisions.md:829, :832): the body's shoulder pivot in eye space, model px, before the c80
     * forward set: 5 px to the side of the eye and 3.65 (eye to neck pivot, tools/rig/own_view.py:30) + 2 (arm pivot below the neck,
     * joints.json) = 5.65 px below it (docs/concepts/combat-own-view/body/frames.md, :26-27 above, RigOwnViewScreen :29-30).
     */
    public static final float BODY_SHOULDER_X_PX = 5F, BODY_SHOULDER_DOWN_PX = 5.65F;

    /**
     * lq-406 G5a3: the posed arm's chain. The arm is the body's: model space as the entity renderer has it (the third person draws with
     * {@code scale(-1, -1, 1)}: model x to the left, y down, front at -z, so eye x = -x, y = -y, z = z, which is {@code R = rotZ(180)}), the
     * arm part's pivot on the BODY's shoulder ({@link #BODY_SHOULDER_X_PX}), the joint angles the anatomical ones on the part (zero is the arm
     * hanging), with no vanilla first-person place or rest offset under it: {@code T(-anchor) x T(shoulder - R p) x R}, {@code p} the arm part's
     * pivot in the part's own frame. The pose stack arrives with the vanilla anchor on it
     * (equip drop, c80 forward set, hand clip and the view's bob and sway outside it); this takes the anchor off and leaves those. Use only for
     * a posed class; an unposed item keeps {@link #chain}.
     */
    public static Matrix4f bodyChain(Matrix4f out, int f) {
        return bodyChain(out, f, 0F, 0.0);
    }

    /**
     * lq-406 G5c, PROVISIONAL(own-view-carry-pose) (USER decisions.md:842): the own arm hangs from the trunk, not the view. The head pitches
     * {@code pitchDeg} (positive looking down) about the neck pivot, {@link #NECK_BELOW_EYE_PX} below the eye; the shoulders stay with the
     * torso, so the arm's place in the world does not change with the look: the eye moves, the arm does not. In view space the body frame (origin
     * at the neck pivot) is {@code T(0, -neck, 0) x Rx(pitch)}; the c80 push ({@code forwardBlocks}) stays along the body's level forward, so it is
     * taken off the view-space stack here and put back inside the pitch. Pitch 0 is {@link #bodyChain(Matrix4f, int)} as G5a3 had it.
     */
    public static Matrix4f bodyChain(Matrix4f out, int f, float pitchDeg, double forwardBlocks) {
        Matrix4f r = new Matrix4f().rotateZ((float) Math.PI);
        Vector3f p = r.transformPosition(new Vector3f(f * RigOwnViewScreen.PIVOT_X * PX, RigOwnViewScreen.PIVOT_Y * PX, 0F));
        float fwd = (float) forwardBlocks;
        return out.identity().translate(-f * ANCHOR_X, -ANCHOR_Y, -ANCHOR_Z)
                .translate(0F, 0F, fwd).translate(0F, -NECK_BELOW_EYE_PX * PX, 0F).rotateX((float) Math.toRadians(pitchDeg)).translate(0F, 0F, -fwd)
                .translate(f * BODY_SHOULDER_X_PX * PX - p.x, -(BODY_SHOULDER_DOWN_PX - NECK_BELOW_EYE_PX) * PX - p.y, -p.z).mul(r);
    }

    /** lq-406 G5c: the neck pivot below the eye (tools/rig/own_view.py:30, frames.md); the head pitches about it. */
    public static final float NECK_BELOW_EYE_PX = 3.65F;

    /**
     * lq-440 part A, PROVISIONAL(eye-on-the-neck): the neck pivot in view space (blocks, eye at the origin) when the head pitches {@code pitchDeg}
     * (positive down) on the two hinges of {@link dev.movingcastle.castlelib.rig.RigEye} (yaw 0: the own arm follows the view's yaw, G5c). The body's
     * frame is the view turned by {@code Rx(pitch)}; the eye in the body frame is the level eye over the pivot plus the function's offset, so the
     * pivot sits at {@code Rx(pitch) x (-eye)}. With one hinge at the pivot this is G5c's {@code (0, -3.65 px, 0)}.
     */
    public static Vector3f eyeNeckPivot(float pitchDeg, Vector3f out) {
        float[] o = new float[3];
        dev.movingcastle.castlelib.rig.RigEye.offset(pitchDeg, 0F, o);
        // body frame: x right, y up, z forward is view -z
        out.set(o[0], NECK_BELOW_EYE_PX * PX + o[1], -o[2]).negate();
        return new Matrix4f().rotateX((float) Math.toRadians(pitchDeg)).transformPosition(out);
    }

    /** lq-440 part A: {@link #bodyChain(Matrix4f, int, float, double)} with the neck pivot of {@link #eyeNeckPivot}: the arm stays put while the eye moves. */
    public static Matrix4f bodyChainEye(Matrix4f out, int f, float pitchDeg, double forwardBlocks) {
        Matrix4f r = new Matrix4f().rotateZ((float) Math.PI);
        Vector3f p = r.transformPosition(new Vector3f(f * RigOwnViewScreen.PIVOT_X * PX, RigOwnViewScreen.PIVOT_Y * PX, 0F));
        Vector3f piv = eyeNeckPivot(pitchDeg, new Vector3f());
        float fwd = (float) forwardBlocks;
        return out.identity().translate(-f * ANCHOR_X, -ANCHOR_Y, -ANCHOR_Z)
                .translate(0F, 0F, fwd).translate(piv).rotateX((float) Math.toRadians(pitchDeg)).translate(0F, 0F, -fwd)
                .translate(f * BODY_SHOULDER_X_PX * PX - p.x, -(BODY_SHOULDER_DOWN_PX - NECK_BELOW_EYE_PX) * PX - p.y, -p.z).mul(r);
    }

    /** lq-440 part A: {@link #bodyPartFrame(Matrix4f, int, double, float)} with the neck pivot of {@link #eyeNeckPivot}. */
    public static Matrix4f bodyPartFrameEye(Matrix4f out, int f, double forwardBlocks, float pitchDeg) {
        Matrix4f r = new Matrix4f().rotateZ((float) Math.PI);
        return out.identity().translate(eyeNeckPivot(pitchDeg, new Vector3f())).rotateX((float) Math.toRadians(pitchDeg))
                .translate(f * BODY_SHOULDER_X_PX * PX, -(BODY_SHOULDER_DOWN_PX - NECK_BELOW_EYE_PX) * PX, -(float) forwardBlocks).mul(r);
    }

    /**
     * lq-406 G5a3: the posed arm part's frame in view space (its origin is the pivot, before the shoulder rotation), with the c80 forward set
     * {@code forwardBlocks}; the frame {@link #bodyChain} and the part's own pivot translate leave.
     */
    public static Matrix4f bodyPartFrame(Matrix4f out, int f, double forwardBlocks) {
        return bodyPartFrame(out, f, forwardBlocks, 0F);
    }

    /** lq-406 G5c: {@link #bodyPartFrame(Matrix4f, int, double)} with the look pitched {@code pitchDeg} (positive down) about the neck pivot. */
    public static Matrix4f bodyPartFrame(Matrix4f out, int f, double forwardBlocks, float pitchDeg) {
        Matrix4f r = new Matrix4f().rotateZ((float) Math.PI);
        return out.identity().translate(0F, -NECK_BELOW_EYE_PX * PX, 0F).rotateX((float) Math.toRadians(pitchDeg))
                .translate(f * BODY_SHOULDER_X_PX * PX, -(BODY_SHOULDER_DOWN_PX - NECK_BELOW_EYE_PX) * PX, -(float) forwardBlocks).mul(r);
    }

    /**
     * Where a point of the arm model (model pixels, arm axis x of the shoulder / hand) lands in view space, idle (equip 0, no swing),
     * with the c80 forward set {@code forwardBlocks} (view space, blocks, positive pushes the arms away from the eye).
     */
    public static Vector3f toView(int f, RigHandFov.Grip g, double forwardBlocks, float yPx, Vector3f out) {
        Matrix4f m = chain(new Matrix4f(), f, g);
        out.set(-f * PIVOT_X_PX * PX, yPx * PX, 0F);
        m.transformPosition(out);
        out.add(f * ANCHOR_X, ANCHOR_Y, ANCHOR_Z - (float) forwardBlocks);
        return out;
    }

    /** The shoulder end of the arm axis in view space (idle, see {@link #toView}). */
    public static Vector3f shoulder(int f, RigHandFov.Grip g, double forwardBlocks) {
        return toView(f, g, forwardBlocks, 0F, new Vector3f());
    }

    /**
     * True when {@code p} (view space, -z ahead) is outside a picture of vertical field of view {@code fovDeg} and {@code aspect}:
     * behind the eye counts as outside.
     */
    public static boolean outsidePicture(Vector3f p, double fovDeg, double aspect) {
        if (!(p.z < 0F)) return true;
        double t = Math.tan(Math.toRadians(fovDeg) / 2.0);
        double nx = p.x / -p.z / (t * aspect), ny = p.y / -p.z / t;
        return Math.abs(nx) > 1.0 || Math.abs(ny) > 1.0;
    }
}
