package dev.movingcastle.castlelib.rig;

import dev.movingcastle.castlelib.rig.math.RigRootMath;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Where the head part's eye is, as the figure is drawn (the own camera in {@code own_body_view = c80} sits there). Pure maths, no client classes.
 * Model space: px, x to the player's left, y down, z back, the neck pivot at the origin (the head part's pivot at rest); the figure is drawn at
 * {@link RigEye#FIGURE_SCALE} with its soles {@link RigEye#GROUND_BELOW_NECK_PX} below the pivot. The eye is {@code (0, -EYE_UP_PX, -EYE_FORWARD_PX)} in
 * the head part's frame ({@link RigEye#EYE_UP_PX} above the part's pivot, 2 px forward of the axis), so with no pose it is vanilla's eye height (24 + 3.65) x
 * 0.9375 / 16 = 1.620 blocks, {@link #EYE_FORWARD_PX} x 0.9375 / 16 = 0.117 block forward of vanilla's.
 *
 * <p>Body frame of the result: blocks from the feet, x to the player's right, y up, z forward (the frame {@link RigEye#offset} uses).
 */
public final class RigHeadEye {
    /**
     * DECIDED(eye-halfway-back), USER 2026-12-11 ("Eye halfway back"): how far in front of the head's axis the camera sits, px: halfway between the axis and
     * the head cube's face plane (the cube is 8 px deep, the axis in its middle, the face 4 px forward). The eye is at (0, -EYE_UP_PX, -EYE_FORWARD_PX) px
     * in the head part's frame (z back is positive, so forward is negative): 2 px inside the head cube, which is never drawn into the own view (see
     * {@code OwnBodyEyeProof}). No set-back of the drawn body applies with it.
     */
    public static final float EYE_FORWARD_PX = 2F;
    /** PROVISIONAL(bob-off-filter): time constant, ticks, of the low-pass that takes the root's rise and dip out of the camera with view bobbing off. */
    public static final double STEADY_TICKS = 6.0;

    /** One step of the steadying low-pass: {@code prev} moved toward {@code rise} over {@code dtTicks} with time constant {@code tauTicks}. Pure. */
    public static double steady(double rise, double prev, double dtTicks, double tauTicks) {
        return prev + (rise - prev) * (1.0 - Math.exp(-dtTicks / tauTicks));
    }
    private static final Matrix4f PART = new Matrix4f(), ROOT = new Matrix4f(), M = new Matrix4f();
    private static final Vector3f P = new Vector3f();

    private RigHeadEye() {
    }

    /**
     * The eye in model space, in blocks before the figure scale ({@code ModelPart.translateAndRotate}: the pivot in px/16, then {@code rotateZYX(zRot,
     * yRot, xRot)}), into {@code out}. Call on the client thread only (one scratch).
     */
    public static Vector3f partEye(float x, float y, float z, float xRot, float yRot, float zRot, Vector3f out) {
        out.set(0F, -RigEye.EYE_UP_PX / 16F, -EYE_FORWARD_PX / 16F);
        PART.identity().translate(x / 16F, y / 16F, z / 16F).rotateZYX(zRot, yRot, xRot).transformPosition(out);
        return out;
    }

    /**
     * The head eye in the body frame (right, up, forward; blocks from the feet) into {@code out} (3), for a head part state
     * ({@code x y z} in px, {@code xRot yRot zRot} in radians, ModelPart order), the pose's root channels ({@code root}: shifts px x y z, then yaw,
     * pitch, roll radians as {@code RigPose} accumulates them; null = none) with its pivot flag {@code hip}, the stack's stance yaw in degrees
     * ({@code RigPose} {@code stack.mulPose(YP(yaw))}) and the ground offset in px ({@code stack.translate(0, ground / 16, 0)}). The order is the
     * stack's: yaw, ground, root, then the head part.
     */
    public static void eyeBody(float x, float y, float z, float xRot, float yRot, float zRot, float[] root, boolean hip, float stanceYawDeg,
                               float groundPx, float[] out) {
        partEye(x, y, z, xRot, yRot, zRot, P);
        M.identity().rotateY((float) Math.toRadians(stanceYawDeg)).translate(0F, groundPx / 16F, 0F);
        if (root != null && !RigRootMath.isZero(root)) M.mul(RigRootMath.fromChannels(root, hip, ROOT));
        M.transformPosition(P);
        float s = RigEye.FIGURE_SCALE;
        out[0] = -P.x * s;
        out[1] = (RigEye.GROUND_BELOW_NECK_PX / 16F - P.y) * s;
        out[2] = -P.z * s;
    }

    /** A world offset {@code (dx, dy, dz)} blocks to the body frame (right, up, forward) for a body yaw in degrees (the inverse of {@link RigEye#worldX}). */
    public static void worldToBody(double dx, double dy, double dz, float bodyYawDeg, float[] out) {
        double r = Math.toRadians(bodyYawDeg), s = Math.sin(r), c = Math.cos(r);
        out[0] = (float) -(dx * c + dz * s);
        out[1] = (float) dy;
        out[2] = (float) (-dx * s + dz * c);
    }

    /**
     * The face eye with no RigEye chain (eye_on_neck off), as an offset from vanilla's eye into {@code d} (blocks, world): the head turned by the look about
     * the neck pivot, {@link RigEye#EYE_UP_PX} below the eye: {@code R(pitch, yaw) * (0, EYE_UP_PX, EYE_FORWARD_PX) * BLOCKS_PER_PX - (0, EYE_UP_PX * BLOCKS_PER_PX, 0)}.
     * With the look {@code L = (-sin y cos p, -sin p, cos y cos p)} and the head's up {@code U = (-sin y sin p, cos p, cos y sin p)} (degrees, pitch down
     * positive): {@code d = U * up + L * forward - (0, up, 0)}.
     */
    public static void faceOffsetFromVanilla(float pitchDeg, float yawDeg, double[] d) {
        double p = Math.toRadians(pitchDeg), y = Math.toRadians(yawDeg);
        double sp = Math.sin(p), cp = Math.cos(p), sy = Math.sin(y), cy = Math.cos(y);
        double up = RigEye.EYE_UP_PX * RigEye.BLOCKS_PER_PX, fwd = EYE_FORWARD_PX * RigEye.BLOCKS_PER_PX;
        d[0] = -sy * sp * up - sy * cp * fwd;
        d[1] = cp * up - sp * fwd - up;
        d[2] = cy * sp * up + cy * cp * fwd;
    }
}
