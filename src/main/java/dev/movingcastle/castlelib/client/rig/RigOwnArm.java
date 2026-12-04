package dev.movingcastle.castlelib.client.rig;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * lq-406b, PROVISIONAL(fp-body-fov) and PROVISIONAL(c80-grip): the own arm drawn with the held item under the {@code c80} own body
 * view. Pure (JOML only) so the headless tests reach it; the draw is {@code AnimOwnArmDraw}.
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
                .rotateZ((float) Math.toRadians(f * g.roll()))
                .rotateY((float) Math.toRadians(f * 45.0))
                .translate(f * -1F, 3.6F, 3.5F)
                .rotateZ((float) Math.toRadians(f * 120.0))
                .rotateX((float) Math.toRadians(200.0))
                .rotateY((float) Math.toRadians(f * -135.0))
                .translate(f * 5.6F, 0F, 0F);
    }

    /**
     * Where a point of the arm model (model pixels, arm axis x of the shoulder / hand) lands in view space, idle (equip 0, no swing),
     * with the c80 forward set {@code forwardBlocks} (view space, blocks, positive pushes the arms away from the eye).
     */
    public static Vector3f toView(int f, RigHandFov.Grip g, double forwardBlocks, float yPx, Vector3f out) {
        Matrix4f m = itemFrame(new Matrix4f(), f, g).mul(chain(new Matrix4f(), f, g));
        out.set(-f * PIVOT_X_PX * PX, yPx * PX, 0F);
        m.transformPosition(out);
        out.add(f * ANCHOR_X, ANCHOR_Y, ANCHOR_Z - (float) forwardBlocks);
        return out;
    }

    /**
     * lq-406d, PROVISIONAL(c80-grip): the item's own move for a grip entry ({@code item_right/down/depth} px, {@code item_roll} degrees),
     * multiplied onto the pose stack at the item's anchor before the item and the arm are drawn (the arm's {@link #chain} follows it).
     * Identity for an entry that does not move the item. {@code f} is +1 right hand, -1 left (mirrors the right).
     */
    public static Matrix4f itemFrame(Matrix4f out, int f, RigHandFov.Grip g) {
        out.identity();
        if (!g.movesItem()) return out;
        return out.translate((float) (f * g.itemRight()) * PX, (float) -g.itemDown() * PX, (float) -g.itemDepth() * PX)
                .rotateZ((float) Math.toRadians(f * g.itemRoll()));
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
