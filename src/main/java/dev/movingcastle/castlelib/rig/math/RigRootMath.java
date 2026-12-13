package dev.movingcastle.castlelib.rig.math;

import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * Animation batch 0 part B: the root joint's transform, pure (JOML only), so a headless test can prove every sign.
 *
 * <p><b>Frame.</b> The matrix is multiplied onto the pose stack in the model frame the entity renderer leaves after
 * {@code setupAnim}: x, y and z are the model's own axes in blocks, with y pointing DOWN (the renderer scales by (-1,-1,1))
 * and the model's front along -z. The body's own right is therefore -x, up is -y and forward is -z.
 *
 * <p><b>Signs</b> (the table's {@code sign_basis} holds with sign +1 on all six axes):
 * <ul>
 * <li>{@code shift_x} positive = toward the body's own right: translate by -x. {@code shift_y} positive = up: translate by
 * -y. {@code shift_z} positive = forward: translate by -z.</li>
 * <li>{@code yaw} positive turns the front to the body's right: a rotation about +y by +yaw (front (0,0,-1) goes to
 * (-sin, 0, -cos): toward -x).</li>
 * <li>{@code pitch} positive tips the top forward: a rotation about +x by +pitch (the up vector (0,-1,0) goes to
 * (0, -cos, -sin): toward -z).</li>
 * <li>{@code roll} positive tips the top to the body's right: a rotation about +z by -roll (up (0,-1,0) goes to
 * (-sin, -cos, 0): toward -x).</li>
 * </ul>
 * Rotation order is yaw, then pitch, then roll, each about the already-turned body axes (Ry * Rx * Rz). The transform is
 * {@code T(shift) * T(pivot) * R * T(-pivot)}: the pivot is the foot plane (default) or the hip, and the shifts are applied
 * outermost, so {@code shift_y} is exactly up whatever the tilt.
 *
 * <p>The shifts are clamped here as a second guard of the hitbox rule (spec section 5): x to +-2 px, z to [-4, +2] px (back limit {@link #BACK_LIMIT_PX}), y to [-24, +2] px on a level body, [-24, +8] px while turned over (root pitch or roll of 45 degrees or more, lq-376).
 */
public final class RigRootMath {
    /** The hitbox tolerance in px (GUESS; the kept minority wants 0). One constant for the three shift clamps. */
    public static final float TOLERANCE_PX = 2F;
    /**
     * The back limit of {@code shift_z} in px: vanilla's crouch moves the legs 4 px back (HumanoidModel.java:197-198);
     * batch 1's sneak sets the hips 3.2 px back. Mirrors {@code joints.json} root {@code shift_z.min} (this class keeps its
     * own copy of the limits, as it did for the others). The forward limit stays {@link #TOLERANCE_PX}.
     */
    public static final float BACK_LIMIT_PX = 4F;
    /**
     * lq-376 (USER decisions.md:751, option A, lift to floor only): a turned body (root pitch or roll of {@link #TURNED_DEG}
     * degrees or more) may be lifted up to this many px, so a body turned over about the hip comes back to the floor (head
     * down, hip 12 px up, head top 20 px from the hip: at most 8). Mirrors {@code joints.json} root {@code shift_y.max}; a
     * level body keeps {@link #TOLERANCE_PX}. {@code AnimLint} flags a key that lifts the lowest point over 2 px above ground.
     */
    public static final float TURNED_LIFT_PX = 8F;
    /** The root pitch or roll, in degrees, from which the body counts as turned over (USER decisions.md:751). */
    public static final float TURNED_DEG = 45F;
    /** The lowest drawn shift (body down to the ground plane from the head height), px. */
    public static final float MAX_DROP_PX = 24F;
    /** Pivot heights in the model frame (y down, px): the foot plane and the hip. */
    public static final float FEET_Y_PX = 24F, HIP_Y_PX = 12F;

    private RigRootMath() {
    }

    /** True when all six root values are zero (a zero root touches no matrix). */
    public static boolean isZero(float[] channels) {
        return channels[0] == 0F && channels[1] == 0F && channels[2] == 0F && channels[3] == 0F && channels[4] == 0F && channels[5] == 0F;
    }

    public static float clampX(float px) {
        return Math.max(-TOLERANCE_PX, Math.min(TOLERANCE_PX, px));
    }

    /** The forward shift: +2 px forward, {@link #BACK_LIMIT_PX} back. */
    public static float clampZ(float px) {
        return Math.max(-BACK_LIMIT_PX, Math.min(TOLERANCE_PX, px));
    }

    /** The level lift: {@code shift_y} of a level body (a one-argument caller, the lint's level rule). */
    public static float clampY(float px) {
        return Math.max(-MAX_DROP_PX, Math.min(TOLERANCE_PX, px));
    }

    /** True when the body is turned over: root pitch or roll of {@link #TURNED_DEG} degrees or more (angles taken to -180..180). */
    public static boolean isTurned(float pitchDeg, float rollDeg) {
        return Math.abs(wrap(pitchDeg)) >= TURNED_DEG || Math.abs(wrap(rollDeg)) >= TURNED_DEG;
    }

    /**
     * The lift clamp (lq-376, USER decisions.md:751, "lift to floor only"): up to {@link #TURNED_LIFT_PX} while the body is
     * turned over ({@link #isTurned}), else {@link #TOLERANCE_PX}; down to {@code -MAX_DROP_PX}. A compare or two, no allocation.
     */
    public static float clampY(float px, float pitchDeg, float rollDeg) {
        return Math.max(-MAX_DROP_PX, Math.min(isTurned(pitchDeg, rollDeg) ? TURNED_LIFT_PX : TOLERANCE_PX, px));
    }

    private static float wrap(float deg) {
        if (deg >= -180F && deg <= 180F) return deg;
        float d = deg % 360F;
        return d > 180F ? d - 360F : d < -180F ? d + 360F : d;
    }

    /**
     * Fills {@code out} with the root transform. Shifts in px and angles in degrees, as the table gives them (signs as in
     * the class comment); {@code hip} selects the hip pivot, else the feet.
     */
    public static Matrix4f matrix(float shiftX, float shiftY, float shiftZ, float yawDeg, float pitchDeg, float rollDeg, boolean hip, Matrix4f out) {
        float py = (hip ? HIP_Y_PX : FEET_Y_PX) / 16F;
        out.identity();
        out.translate(-clampX(shiftX) / 16F, -clampY(shiftY, pitchDeg, rollDeg) / 16F,-clampZ(shiftZ) / 16F);
        out.translate(0F, py, 0F);
        out.rotateY((float) Math.toRadians(yawDeg));
        out.rotateX((float) Math.toRadians(pitchDeg));
        out.rotateZ((float) Math.toRadians(-rollDeg));
        out.translate(0F, -py, 0F);
        return out;
    }

    /** As {@link #matrix} from the six channel values the pose event accumulates: shifts in px, rotations in radians. */
    public static Matrix4f fromChannels(float[] c, boolean hip, Matrix4f out) {
        return matrix(c[0], c[1], c[2], (float) Math.toDegrees(c[3]), (float) Math.toDegrees(c[4]), (float) Math.toDegrees(c[5]), hip, out);
    }

    /**
     * Part F: the shift (blocks, model frame, y down) that turns a rotation about the hip into the same rotation about the feet:
     * {@code (I - R) * (feet - hip)}, with {@code R} = Ry(yaw) Rx(pitch) Rz(-roll) of the angles (radians, as the channels hold them).
     * Adding it outermost to {@code T(hip) R T(-hip)} gives {@code T(feet) R T(-feet)} exactly. Writes 3 floats into {@code out}; no allocation.
     */
    public static void hipToFeetShift(float yawRad, float pitchRad, float rollRad, float[] out) {
        float v = (FEET_Y_PX - HIP_Y_PX) / 16F;
        float tc = (float) Math.cos(-rollRad), ts = (float) Math.sin(-rollRad);
        float pc = (float) Math.cos(pitchRad), ps = (float) Math.sin(pitchRad);
        float yc = (float) Math.cos(yawRad), ys = (float) Math.sin(yawRad);
        // R * (0, 1, 0): Rz, then Rx, then Ry
        float x = -ts, y = tc, z = 0F;
        float y2 = y * pc - z * ps, z2 = y * ps + z * pc;
        float x3 = x * yc + z2 * ys, z3 = -x * ys + z2 * yc;
        out[0] = -x3 * v;
        out[1] = v - y2 * v;
        out[2] = -z3 * v;
    }

    /** Part F: {@link #fromChannels} plus the base's hip-to-feet correction (pre-multiplied translation) when {@code hip} and {@code base} (yaw, pitch, roll radians) is not zero. */
    public static Matrix4f fromChannels(float[] c, boolean hip, float[] base, float[] scratch, Matrix4f out) {
        fromChannels(c, hip, out);
        if (hip && base != null && (base[0] != 0F || base[1] != 0F || base[2] != 0F)) {
            hipToFeetShift(base[0], base[1], base[2], scratch);
            out.m30(out.m30() + scratch[0]);
            out.m31(out.m31() + scratch[1]);
            out.m32(out.m32() + scratch[2]);
        }
        return out;
    }

    /** The rotation part of {@code m} for the stack's normal matrix. */
    public static Matrix3f normal(Matrix4f m, Matrix3f out) {
        return out.set(m);
    }
}
