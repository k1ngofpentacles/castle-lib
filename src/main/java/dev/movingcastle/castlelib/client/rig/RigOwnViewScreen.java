package dev.movingcastle.castlelib.client.rig;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.movingcastle.castlelib.rig.anim.AnimBodyView;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * PROVISIONAL(c80-hand-frame) (lq-406 G2, brief castle-lib-g2-trident-hold): a pure screen check of the own arm holding an item under
 * {@code c80}, to fit a {@code holds} entry and to test it. JOML and gson only. It projects through the SAME composition the draw uses, by
 * calling the same classes: the anchor at idle (vanilla's {@code applyItemArmTransform}, equip 0) pushed away by the c80 forward set
 * ({@link AnimBodyView#armsForwardBlocks}), {@link RigOwnArm#chain} (the grip is the arm's pose), the arm part's frame
 * ({@code ModelPart.translateAndRotate} of the wide right arm at pivot (-5, 2, 0) with the idle bob {@code zRot} 0.1), no hand frame (the
 * hinges are straight: {@link RigPose#handFrame} returns none), {@link RigHold#local} with the entry's hold matrix, then the item's
 * {@code THIRD_PERSON_RIGHT_HAND} display transform ({@code ItemTransform.apply}, read from the client jar's {@code trident_in_hand.json}),
 * the {@code translate(-0.5)} of {@code ItemRenderer.render} and the trident renderer's {@code scale(1, -1, -1)}
 * ({@code BlockEntityWithoutLevelRenderer.renderByItem}).
 *
 * <p>Screen numbers are shares of the picture: x from the left, y from the top; FOV {@link #FOV}, aspect {@link #ASPECT}, level look. The
 * third person's item frame relative to the arm part is the same chain from {@link RigHold#local} on (G1a parity), so the trident's points
 * in the arm part's frame ({@link #partPoint}) are the third person's too.
 */
public final class RigOwnViewScreen {
    public static final double FOV = 80.0, ASPECT = 16.0 / 9.0;
    /** The judge's fist: 0.105 of the height (the same height RigGripScreen used before lq-406 G1a). */
    public static final double FIST_H = 0.105;
    /** The arm model: wide arm, part at (-5, 2, 0), box x -3..1, y -2..10, z -2..2; bob zRot at age 0 is +0.1 (HumanoidModel.setupAnim). */
    public static final float PIVOT_X = -5F, PIVOT_Y = 2F, BOX_MIN_X = -3F, BOX_MAX_X = 1F, BOX_TOP_Y = -2F, BOX_HAND_Y = 10F, BOX_HALF_Z = 2F;
    public static final float ARM_ZROT = 0.1F;
    /** The elbow hinge: 4.2 px below the arm pivot (joints.json elbow.hinge_px). */
    public static final float ELBOW_Y = 4.2F;
    /** TridentModel: pole y 2..27 (model y runs down), middle spike tip -4, side spike tips -3 at x +-2. */
    public static final float TRIDENT_BUTT_Y = 27F, TRIDENT_TIP_Y = -4F, TRIDENT_SIDE_TIP_Y = -3F, TRIDENT_SIDE_X = 2F;
    private static final float PX = 1F / 16F;

    private RigOwnViewScreen() {
    }

    /** An {@code ItemTransform}: rotation (degrees, applied as {@code rotationXYZ}), translation (1/16 block) and scale. */
    public record Display(float[] rot, float[] tr, float[] scale) {
        /** The {@code display.thirdperson_righthand} of an item model's JSON. */
        public static Display thirdPersonRightHand(JsonObject model) {
            JsonObject d = model.getAsJsonObject("display").getAsJsonObject("thirdperson_righthand");
            return new Display(vec(d.getAsJsonArray("rotation")), vec(d.getAsJsonArray("translation")), vec(d.getAsJsonArray("scale")));
        }

        static float[] vec(JsonArray a) {
            return new float[] {a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat()};
        }
    }

    /** Where a view-space point lands, shares of the picture ({x, y}); NaN when it is not in front of the eye. */
    public static double[] screen(Vector3f p) {
        if (!(p.z < 0F)) return new double[] {Double.NaN, Double.NaN};
        double t = Math.tan(Math.toRadians(FOV) / 2.0);
        double nx = p.x / -p.z / (t * ASPECT), ny = p.y / -p.z / t;
        return new double[] {(nx + 1) / 2, (1 - ny) / 2};
    }

    /** View space from the right arm part's frame (the frame {@code translateToHand} leaves), idle, c80 forward set. */
    public static Matrix4f partFrame(Matrix4f out, RigHandFov.Grip grip) {
        return partFrame(out, grip, 1);
    }

    /**
     * lq-406 G3: the same for either arm; {@code f} +1 right, -1 left (the left arm mirrors: anchor x, pivot x +5, bob zRot -0.1 at age 0,
     * {@code HumanoidModel.setupAnim}: {@code leftArm.zRot -= cos(0) * 0.05 + 0.05}).
     */
    public static Matrix4f partFrame(Matrix4f out, RigHandFov.Grip grip, int f) {
        float fwd = (float) AnimBodyView.armsForwardBlocks();
        return out.identity().translate(f * RigOwnArm.ANCHOR_X, RigOwnArm.ANCHOR_Y, RigOwnArm.ANCHOR_Z - fwd)
                .mul(RigOwnArm.chain(new Matrix4f(), f, grip))
                .translate(f * PIVOT_X * PX, PIVOT_Y * PX, 0F).rotateZYX(f * ARM_ZROT, 0F, 0F);
    }

    /** View space from the item's frame after the hold ({@code RigHold.local} off the arm part, straight hand). */
    public static Matrix4f itemFrame(Matrix4f out, RigHandFov.Grip grip, RigHolds.Hold hold) {
        Matrix4f local = RigHold.local(new Matrix4f(), null, false, hold.matrix());
        return partFrame(out, grip).mul(local);
    }

    /** View space from a model point of the trident (model px, y runs down): item frame, display transform, -0.5, scale(1, -1, -1). */
    public static Matrix4f tridentModelFrame(Matrix4f out, RigHandFov.Grip grip, RigHolds.Hold hold, Display d) {
        itemFrame(out, grip, hold);
        out.translate(d.tr()[0] * PX, d.tr()[1] * PX, d.tr()[2] * PX)
                .rotate(new Quaternionf().rotationXYZ((float) Math.toRadians(d.rot()[0]), (float) Math.toRadians(d.rot()[1]), (float) Math.toRadians(d.rot()[2])))
                .scale(d.scale()[0], d.scale()[1], d.scale()[2])
                .translate(-0.5F, -0.5F, -0.5F).scale(1F, -1F, -1F);
        return out;
    }

    /** A point of the arm box (box-local px: x, y down from the pivot, z) in view space. */
    public static Vector3f armPoint(RigHandFov.Grip grip, float bx, float by, float bz) {
        return partFrame(new Matrix4f(), grip).transformPosition(new Vector3f(bx * PX, by * PX, bz * PX));
    }

    /** The silhouette box of a ring of the arm at box y {@code by}: {minX, maxX, minY (top), maxY} of the four corners, shares of the picture. */
    public static double[] armRing(RigHandFov.Grip grip, float by) {
        double x0 = 9, x1 = -9, y0 = 9, y1 = -9;
        for (float bx : new float[] {BOX_MIN_X, BOX_MAX_X}) {
            for (float bz : new float[] {-BOX_HALF_Z, BOX_HALF_Z}) {
                double[] s = screen(armPoint(grip, bx, by, bz));
                x0 = Math.min(x0, s[0]);
                x1 = Math.max(x1, s[0]);
                y0 = Math.min(y0, s[1]);
                y1 = Math.max(y1, s[1]);
            }
        }
        return new double[] {x0, x1, y0, y1};
    }

    /** The judge's fist: {left, right, top, bottom}; the top is the silhouette top of the arm's hand end, {@link #FIST_H} tall. */
    public static double[] fist(RigHandFov.Grip grip) {
        double[] r = armRing(grip, BOX_HAND_Y);
        return new double[] {r[0], r[1], r[2], r[2] + FIST_H};
    }

    // ---- lq-406 G3, PROVISIONAL(c80-hand-frame): the shield on the left (off-hand) arm, strapped to the forearm ----

    /** The shield model: plate addBox(-6, -11, -2, 12, 22, 1), handle addBox(-1, -3, -1, 2, 6, 6) (ShieldModel.createLayer, model px, y runs down after the renderer's flip). */
    public static final float SHIELD_PLATE_HALF_W = 6F, SHIELD_PLATE_TOP = -11F, SHIELD_PLATE_BOTTOM = 11F, SHIELD_PLATE_FRONT_Z = -2F, SHIELD_PLATE_BACK_Z = -1F;
    public static final float SHIELD_HANDLE_Z_MID = 2F;

    /** A point of the arm box on arm {@code f} (+1 right, -1 left; box-local px as {@link #armPoint}: x as the right arm's, mirrored for the left) in view space. */
    public static Vector3f armPoint(RigHandFov.Grip grip, int f, float bx, float by, float bz) {
        return partFrame(new Matrix4f(), grip, f).transformPosition(new Vector3f(f * bx * PX, by * PX, bz * PX));
    }

    /** {@link #armRing} for arm {@code f}. */
    public static double[] armRing(RigHandFov.Grip grip, int f, float by) {
        double x0 = 9, x1 = -9, y0 = 9, y1 = -9;
        for (float bx : new float[] {BOX_MIN_X, BOX_MAX_X}) {
            for (float bz : new float[] {-BOX_HALF_Z, BOX_HALF_Z}) {
                double[] s = screen(armPoint(grip, f, bx, by, bz));
                x0 = Math.min(x0, s[0]);
                x1 = Math.max(x1, s[0]);
                y0 = Math.min(y0, s[1]);
                y1 = Math.max(y1, s[1]);
            }
        }
        return new double[] {x0, x1, y0, y1};
    }

    /** {@link #fist} for arm {@code f}. */
    public static double[] fist(RigHandFov.Grip grip, int f) {
        double[] r = armRing(grip, f, BOX_HAND_Y);
        return new double[] {r[0], r[1], r[2], r[2] + FIST_H};
    }

    /** {@code ItemTransform.apply(leftHand, pose)} of a {@link Display}, into {@code out} (no right rotation: the shield's display has none). */
    public static Matrix4f displayMatrix(Matrix4f out, Display d, boolean leftHand) {
        float i = leftHand ? -1F : 1F;
        float ry = leftHand ? -d.rot()[1] : d.rot()[1], rz = leftHand ? -d.rot()[2] : d.rot()[2];
        return out.identity().translate(i * d.tr()[0] * PX, d.tr()[1] * PX, d.tr()[2] * PX)
                .rotate(new Quaternionf().rotationXYZ((float) Math.toRadians(d.rot()[0]), (float) Math.toRadians(ry), (float) Math.toRadians(rz)))
                .scale(d.scale()[0], d.scale()[1], d.scale()[2]);
    }

    /** The item JSON's {@code display.<key>} (for example {@code thirdperson_lefthand}). */
    public static Display display(JsonObject model, String key) {
        JsonObject d = model.getAsJsonObject("display").getAsJsonObject(key);
        return new Display(Display.vec(d.getAsJsonArray("rotation")), Display.vec(d.getAsJsonArray("translation")), Display.vec(d.getAsJsonArray("scale")));
    }

    /**
     * The shield model's frame relative to the arm part's frame (blocks; the third person's too, G1a parity): {@code RigHold.local} off the
     * forearm or hand frame {@code segment} (null: straight), the display transform, {@code translate(-0.5)} and the BEWLR's {@code scale(1, -1, -1)}.
     */
    public static Matrix4f shieldInPart(Matrix4f out, Matrix4f segment, RigHolds.Hold hold, Display d, boolean left) {
        RigHold.local(out, segment, left, hold.matrix());
        return out.mul(displayMatrix(new Matrix4f(), d, left)).translate(-0.5F, -0.5F, -0.5F).scale(1F, -1F, -1F);
    }

    /** {@link #shieldInPart} in view space (arm {@code f}'s part frame at the grip). */
    public static Matrix4f shieldModelFrame(Matrix4f out, RigHandFov.Grip grip, RigHolds.Hold hold, Display d, boolean left, Matrix4f segment) {
        return partFrame(out, grip, left ? -1 : 1).mul(shieldInPart(new Matrix4f(), segment, hold, d, left));
    }

    /** A shield model point (px; y and z as ShieldModel's boxes give them) in view space. */
    public static Vector3f shieldPoint(RigHandFov.Grip grip, RigHolds.Hold hold, Display d, boolean left, Matrix4f segment, float x, float y, float z) {
        return shieldModelFrame(new Matrix4f(), grip, hold, d, left, segment).transformPosition(new Vector3f(x * PX, y * PX, z * PX));
    }

    /** A trident model point (x px, y px down, z 0) in view space. */
    public static Vector3f tridentPoint(RigHandFov.Grip grip, RigHolds.Hold hold, Display d, float xPx, float yPx) {
        return tridentModelFrame(new Matrix4f(), grip, hold, d).transformPosition(new Vector3f(xPx * PX, yPx * PX, 0F));
    }

    /** A trident model point in the arm part's frame (blocks): the hold's place on the arm, the same in the third person (G1a parity). */
    public static Vector3f partPoint(RigHolds.Hold hold, Display d, float xPx, float yPx) {
        Matrix4f m = RigHold.local(new Matrix4f(), null, false, hold.matrix());
        m.translate(d.tr()[0] * PX, d.tr()[1] * PX, d.tr()[2] * PX)
                .rotate(new Quaternionf().rotationXYZ((float) Math.toRadians(d.rot()[0]), (float) Math.toRadians(d.rot()[1]), (float) Math.toRadians(d.rot()[2])))
                .scale(d.scale()[0], d.scale()[1], d.scale()[2])
                .translate(-0.5F, -0.5F, -0.5F).scale(1F, -1F, -1F);
        return m.transformPosition(new Vector3f(xPx * PX, yPx * PX, 0F));
    }

    /** The grip's model y of the trident pole at the fraction {@code g} of the length from the butt. */
    public static float tridentGripY(double g) {
        return (float) (TRIDENT_BUTT_Y + g * (TRIDENT_TIP_Y - TRIDENT_BUTT_Y));
    }

    /** x where the line through screen points a and b meets the bottom edge (y = 1); NaN when the line is level or a point is unseen. */
    public static double bottomExitX(double[] a, double[] b) {
        double dy = b[1] - a[1];
        if (Double.isNaN(dy) || Math.abs(dy) < 1e-9) return Double.NaN;
        return a[0] + (b[0] - a[0]) * (1.0 - a[1]) / dy;
    }

    /** True when {@code s} is inside the clear-middle ring (0.125 of the width round the crosshair, USER decisions.md:733). */
    public static boolean inClearMiddle(double[] s) {
        return Math.hypot(s[0] - 0.5, (s[1] - 0.5) / ASPECT) < 0.125;
    }
}
