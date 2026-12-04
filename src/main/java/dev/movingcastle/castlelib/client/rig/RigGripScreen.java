package dev.movingcastle.castlelib.client.rig;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * lq-406d, PROVISIONAL(c80-grip): a pure screen model of the {@code c80} own arm holding an item, used to fit {@code c_grip} to the look
 * judge's targets (docs/consults/look-judge/2026-12-04-castle-lib-own-view-grips.md, sections 2 and 3) and to test it. JOML only, right
 * hand only (the left mirrors it), idle (equip 0, no swing, no clip), level look, FOV {@link #FOV}, aspect {@link #ASPECT}, the c80 forward
 * set. It follows what the game draws: the item's anchor (applyItemArmTransform), the entry's item move ({@link RigOwnArm#itemFrame}), then
 * either the item's first-person display transform (ItemTransform.apply, the item model's {@code firstperson_righthand}) with the item's
 * haft, or the arm ({@link RigOwnArm#chain}) with the arm model's box and the idle bob {@code zRot} ({@code HumanoidModel.setupAnim}
 * :218, {@code AnimationUtils.bobModelPart}, age 0: +0.1 rad for the right arm).
 *
 * <p>Screen numbers are shares of the picture: x from the left, y from the top. The "fist" is the judge's: the silhouette top of the hand
 * end of the arm box, {@link #FIST_H} tall. Checked against the sword still the judge measured (fist top 0.71, grip at (0.725, 0.87), blade
 * tip at (0.83, 0.39), cross wing at (0.69, 0.70)): this model gives fist top 0.69, grip (0.728, 0.865), tip (0.814, 0.383), wing
 * (0.695, 0.714) for the grip that was drawn then.
 */
public final class RigGripScreen {
    public static final double FOV = 80.0, ASPECT = 16.0 / 9.0;
    /** The judge's fist: 0.105 of the height (4 model pixels at about 30 screen pixels each; "two thirds of a fist" is 0.07). */
    public static final double FIST_H = 0.105;
    /** The arm model: wide arm, part at (-5, 2, 0), box x -3..1, y -2..10, z -2..2 (PlayerModel.createMesh), bob zRot at age 0. */
    private static final float PX = 1F / 16F, PIVOT_X = -5F, PIVOT_Y = 2F, BOX_AXIS_X = -1F, ARM_ZROT = 0.1F;

    private RigGripScreen() {
    }

    /**
     * An item as the screen model needs it: its first-person right-hand display transform (rotation about x, y, z in degrees applied as
     * {@code rotationXYZ}, translation in 1/16 block, scale) and its haft as a line from the butt to the head with the grip at the
     * fraction {@code g} of the way along. A sprite item (handheld models: {@code ItemRenderer} draws a one-pixel plane, then translates by
     * -0.5) gives the butt and head in sprite pixels (u right, v up); an entity-drawn item (the trident: scale (1, -1, -1) after the
     * -0.5) gives the pole's model y (down) of the butt in {@code bu} and of the head in {@code hu}.
     */
    public record Shape(String name, float rx, float ry, float rz, float tx, float ty, float tz, float scale, boolean entity,
                        float bu, float bv, float hu, float hv, float g) {
    }

    /** item/handheld.json firstperson_righthand; the iron sword's grip is brown at u = v = 2 to 4, pommel at 0 to 2, cross wings at (2, 9) and (7, 3) (texture read). */
    public static final Shape SWORD = new Shape("sword", 0, -90, 25, 1.13F, 3.2F, 1.13F, 0.68F, false, 0.5F, 0.5F, 16F, 16F, 0.18F);
    /** The iron axe's haft is brown on u = v + 1 from (2.5, 1.5); the head starts near v = 9. */
    public static final Shape AXE = new Shape("axe", 0, -90, 25, 1.13F, 3.2F, 1.13F, 0.68F, false, 2.5F, 1.5F, 14F, 13F, 0.22F);
    /** item/handheld_mace.json firstperson_righthand; the mace's haft runs on u = v from (0.5, 0.5) to about (7, 7), the head above. */
    public static final Shape MACE = new Shape("mace", 0, -90, 25, 0F, 3F, 0.8F, 0.9F, false, 0.5F, 0.5F, 14F, 14F, 0.19F);
    /** item/trident_in_hand.json firstperson_righthand; TridentModel pole y 2..27, spikes up to y -4; the grip at 0.575 from the butt (the judge's 0.55 to 0.6). */
    public static final Shape TRIDENT = new Shape("trident", 0, -90, 25, -3F, 17F, 1F, 1F, true, 27F, 0F, -4F, 0F, 0.575F);

    /** What the screen model predicts, shares of the picture (x from the left, y from the top). */
    public record Result(double fistTop, double fistX, double fistBottom, double stub, double exitX, double haftAngleDeg, double gripError,
                         double gripDepthError, double[] grip, double[] head, double[] butt, double[] capX) {
        /** The whole fist is in the picture, sideways and down. */
        public boolean fistInView() {
            return capX[0] >= 0 && capX[1] <= 1 && fistBottom <= 1.0 && fistTop >= 0;
        }

        /** The head end of the haft is outside the clear-middle ring (0.125 of the width round the crosshair). */
        public boolean outsideRing() {
            return Math.hypot(head[0] - 0.5, (head[1] - 0.5) / ASPECT) >= 0.125;
        }
    }

    private static double[] screen(Vector3f p) {
        double t = Math.tan(Math.toRadians(FOV) / 2.0);
        double nx = p.x / -p.z / (t * ASPECT), ny = p.y / -p.z / t;
        return new double[] {(nx + 1) / 2, (1 - ny) / 2};
    }

    private static Matrix4f base(RigHandFov.Grip g) {
        double fwd = dev.movingcastle.castlelib.rig.anim.AnimBodyView.armsForwardBlocks();
        return new Matrix4f().translate(RigOwnArm.ANCHOR_X, RigOwnArm.ANCHOR_Y, RigOwnArm.ANCHOR_Z - (float) fwd).mul(RigOwnArm.itemFrame(new Matrix4f(), 1, g));
    }

    /** A point of the arm box (box-local x, y, z in model pixels, y 10 is the hand end) in view space. */
    private static Vector3f armPoint(Matrix4f full, float bx, float by, float bz) {
        double c = Math.cos(ARM_ZROT), s = Math.sin(ARM_ZROT);
        float rx = (float) (bx * c - by * s), ry = (float) (bx * s + by * c);
        return full.transformPosition(new Vector3f((PIVOT_X + rx) * PX, (PIVOT_Y + ry) * PX, bz * PX));
    }

    /** Predicts the right hand's screen for {@code grip} holding {@code shape}. */
    public static Result evaluate(Shape shape, RigHandFov.Grip grip) {
        Matrix4f base = base(grip);
        Matrix4f arm = new Matrix4f(base).mul(RigOwnArm.chain(new Matrix4f(), 1, grip));
        double top = 2, xMin = 2, xMax = -1;
        for (float dx : new float[] {-2F, 2F}) {
            for (float dz : new float[] {-2F, 2F}) {
                double[] s = screen(armPoint(arm, BOX_AXIS_X + dx, 10F, dz));
                top = Math.min(top, s[1]);
                xMin = Math.min(xMin, s[0]);
                xMax = Math.max(xMax, s[0]);
            }
        }
        double fistX = (xMin + xMax) / 2.0;
        double[] ax8 = screen(armPoint(arm, BOX_AXIS_X, 8F, 0F));
        double[] sh = screen(armPoint(arm, BOX_AXIS_X, -2F, 0F));
        double dxA = sh[0] - ax8[0], dyA = sh[1] - ax8[1];
        double exitX = ax8[0] + dxA * (1.0 - ax8[1]) / dyA;
        // the item: display transform, then the haft
        Matrix4f frame = new Matrix4f(base).translate(shape.tx * PX, shape.ty * PX, shape.tz * PX)
                .rotateX((float) Math.toRadians(shape.rx)).rotateY((float) Math.toRadians(shape.ry)).rotateZ((float) Math.toRadians(shape.rz))
                .scale(shape.scale);
        if (shape.entity) frame.translate(-0.5F, -0.5F, -0.5F).scale(1F, -1F, -1F);
        float gu = shape.bu + shape.g * (shape.hu - shape.bu), gv = shape.bv + shape.g * (shape.hv - shape.bv);
        Vector3f gp3 = haftPoint(frame, shape, gu, gv), hp3 = haftPoint(frame, shape, shape.hu, shape.hv), bp3 = haftPoint(frame, shape, shape.bu, shape.bv);
        double[] gp = screen(gp3), hp = screen(hp3), bp = screen(bp3);
        double hx = (hp[0] - gp[0]) * ASPECT, hy = hp[1] - gp[1], ax = dxA * ASPECT, ay = dyA;
        double cos = Math.abs(hx * ax + hy * ay) / (Math.hypot(hx, hy) * Math.hypot(ax, ay));
        double ang = Math.toDegrees(Math.acos(Math.min(1.0, cos)));
        double fistY = top + FIST_H / 2.0;
        double gripErr = Math.hypot((gp[0] - fistX) * ASPECT, gp[1] - fistY);
        Vector3f hand = armPoint(arm, BOX_AXIS_X, 8F, 0F);
        return new Result(top, fistX, top + FIST_H, 1.0 - top - FIST_H, exitX, ang, gripErr, Math.abs(gp3.z - hand.z), gp, hp, bp, new double[] {xMin, xMax});
    }

    /** A point on the haft: a sprite point (u, v) in sprite pixels, or for an entity item the pole's model y in {@code u}. */
    private static Vector3f haftPoint(Matrix4f frame, Shape s, float u, float v) {
        if (s.entity) return frame.transformPosition(new Vector3f(0F, u * PX, 0F));
        return frame.transformPosition(new Vector3f(u * PX - 0.5F, v * PX - 0.5F, 0F));
    }
}
