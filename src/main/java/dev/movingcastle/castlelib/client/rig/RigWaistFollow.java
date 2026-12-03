package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.math.RigChain;
import dev.movingcastle.castlelib.rig.math.RigMath;

/**
 * Rig P3: the head and the arms ride the body's upper half (design {@code castle-lib-rig.md} §2, joints.json
 * {@code waist.follows_upper_half}). Pure (no Minecraft classes; doubles for the rotations), one instance per thread.
 *
 * <p>The body's waist frame {@code F = RigMath.farFrame(bodyChain, bodyChain.hingeCount(), hinges)} (the top of the three back bends since the twist chain, part B) lives in the body part's frame. Head and
 * arms are the body's siblings (root parts), so the motion in the model root frame is {@code M = B F B^-1} with
 * {@code B = T(body pivot) R(body angles)}: the body's own vanilla rotation (sneak, swim, attack yaw) stays as vanilla
 * draws it, and a part fixed to the upper half moves as the body's upper-half vertices do. A part drawn at
 * {@code T(p) R} (ModelPart.translateAndRotate) is then drawn at {@code T(M p) (Rot(M) R)}: the pivot moves by {@code M},
 * the rotation is composed and written back as Euler angles in ModelPart's order.
 *
 * <p>Euler order: {@code ModelPart.translateAndRotate} (21.1, ModelPart.java:151) multiplies
 * {@code new Quaternionf().rotationZYX(zRot, yRot, xRot)}, i.e. {@code R = Rz(zRot) Ry(yRot) Rx(xRot)} (x first). The
 * decomposition picks, of the two angle triples giving the same matrix, the one nearest the part's previous angles, each
 * angle unwrapped to within pi of the previous one (vanilla code reading the angles sees small changes); at gimbal lock
 * (|yRot| = 90 degrees) it keeps the previous xRot and solves zRot.
 */
public final class RigWaistFollow {
    private final float[] m16 = new float[16];
    private final float[] work = new float[RigMath.WORK_SIZE];
    private final double[] rb = new double[9];
    private final double[] tmp = new double[9];
    private final double[] rot = new double[9];
    private final double[] part = new double[9];
    private final double[] t = new double[3];
    private final float[] euler = new float[3];
    private boolean ready;

    /**
     * Computes the upper half's motion in the model root frame (px), or returns false (straight, nothing to do).
     *
     * @param hinges the body's hinge array (waist = hinge 0), or null
     * @param bx     the body part's pivot and angles (vanilla's, after setupAnim)
     */
    public boolean frame(RigChain body, float[] hinges, float bx, float by, float bz, float bxRot, float byRot,
                         float bzRot) {
        ready = false;
        if (body == null || hinges == null || body.hingeCount() < 1) return false;
        if (Math.abs(hinges[0]) < RigMath.EPSILON && Math.abs(hinges[1]) < RigMath.EPSILON
                && Math.abs(hinges[2]) < RigMath.EPSILON) return false;
        RigMath.farFrame(body, body.hingeCount(), hinges, m16, work);
        toMatrix(bxRot, byRot, bzRot, rb);
        // F's rotation, row-major from the column-major m16
        double[] f = tmp;
        f[0] = m16[0]; f[1] = m16[4]; f[2] = m16[8];
        f[3] = m16[1]; f[4] = m16[5]; f[5] = m16[9];
        f[6] = m16[2]; f[7] = m16[6]; f[8] = m16[10];
        // rot = rb * f * rb^T
        double[] a = part; // scratch: a = rb * f
        mul(rb, f, a);
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                rot[r * 3 + c] = a[r * 3] * rb[c * 3] + a[r * 3 + 1] * rb[c * 3 + 1] + a[r * 3 + 2] * rb[c * 3 + 2];
            }
        }
        // t = bp + rb * F_t - rot * bp
        double fx = m16[12], fy = m16[13], fz = m16[14];
        for (int r = 0; r < 3; r++) {
            t[r] = (r == 0 ? bx : r == 1 ? by : bz)
                    + rb[r * 3] * fx + rb[r * 3 + 1] * fy + rb[r * 3 + 2] * fz
                    - (rot[r * 3] * bx + rot[r * 3 + 1] * by + rot[r * 3 + 2] * bz);
        }
        ready = true;
        return true;
    }

    /**
     * Smooth joints part 6: the rotation of the waist's far frame (row-major 3x3, the {@code F} of the class note) into
     * {@code out}; false (identity written) when the waist is straight. The arms' seat socket is {@code Rb * F}.
     */
    public boolean farRotation(RigChain body, float[] hinges, double[] out) {
        out[0] = out[4] = out[8] = 1;
        out[1] = out[2] = out[3] = out[5] = out[6] = out[7] = 0;
        if (body == null || hinges == null || body.hingeCount() < 1) return false;
        if (Math.abs(hinges[0]) < RigMath.EPSILON && Math.abs(hinges[1]) < RigMath.EPSILON
                && Math.abs(hinges[2]) < RigMath.EPSILON) return false;
        RigMath.farFrame(body, body.hingeCount(), hinges, m16, work);
        out[0] = m16[0]; out[1] = m16[4]; out[2] = m16[8];
        out[3] = m16[1]; out[4] = m16[5]; out[5] = m16[9];
        out[6] = m16[2]; out[7] = m16[6]; out[8] = m16[10];
        return true;
    }

    /** Twist chain A2: the last {@link #frame}'s rotation {@code Rb F Rb^T} (row-major, root frame) into {@code out}; identity when it was straight. */
    public void rotation(double[] out) {
        if (!ready) {
            out[0] = out[4] = out[8] = 1;
            out[1] = out[2] = out[3] = out[5] = out[6] = out[7] = 0;
            return;
        }
        System.arraycopy(rot, 0, out, 0, 9);
    }

    /**
     * Moves one part with the last {@link #frame}:{@code p} = {x, y, z, xRot, yRot, zRot} (px, radians), in and out.
     * Does nothing unless the last frame returned true.
     */
    public void apply(float[] p) {
        if (!ready) return;
        double x = p[0], y = p[1], z = p[2];
        p[0] = (float) (rot[0] * x + rot[1] * y + rot[2] * z + t[0]);
        p[1] = (float) (rot[3] * x + rot[4] * y + rot[5] * z + t[1]);
        p[2] = (float) (rot[6] * x + rot[7] * y + rot[8] * z + t[2]);
        toMatrix(p[3], p[4], p[5], tmp);
        mul(rot, tmp, part);
        toEuler(part, p[3], p[4], p[5], euler);
        p[3] = euler[0];
        p[4] = euler[1];
        p[5] = euler[2];
    }

    /** Row-major {@code Rz(zRot) Ry(yRot) Rx(xRot)}, as JOML {@code rotationZYX(zRot, yRot, xRot)}. */
    public static void toMatrix(double xRot, double yRot, double zRot, double[] r) {
        double cx = Math.cos(xRot), sx = Math.sin(xRot);
        double cy = Math.cos(yRot), sy = Math.sin(yRot);
        double cz = Math.cos(zRot), sz = Math.sin(zRot);
        r[0] = cz * cy;
        r[1] = cz * sy * sx - sz * cx;
        r[2] = cz * sy * cx + sz * sx;
        r[3] = sz * cy;
        r[4] = sz * sy * sx + cz * cx;
        r[5] = sz * sy * cx - cz * sx;
        r[6] = -sy;
        r[7] = cy * sx;
        r[8] = cy * cx;
    }

    /**
     * Angles {xRot, yRot, zRot} of a row-major rotation {@code Rz Ry Rx}, the triple nearest {@code (px, py, pz)} (see the
     * class note).
     */
    public static void toEuler(double[] r, double px, double py, double pz, float[] out) {
        double cy = Math.sqrt(r[0] * r[0] + r[3] * r[3]);
        double x, y, z;
        if (cy < 1.0E-9) { // gimbal lock: only x - z (y = +90) or x + z (y = -90) is defined; keep the previous x
            x = px;
            y = r[6] < 0 ? Math.PI / 2 : -Math.PI / 2;
            // R's first column is zero; column 1 = (sin(x*s - z)... solve z from rows 0/1 of column 1 with x fixed
            double sx = Math.sin(x), cx = Math.cos(x);
            double s = Math.sin(y);
            // r[1] = cz s sx - sz cx, r[4] = sz s sx + cz cx  ->  z = atan2(s sx r[4] - cx r[1], s sx r[1] + cx r[4])
            z = Math.atan2(s * sx * r[4] - cx * r[1], s * sx * r[1] + cx * r[4]);
            out[0] = (float) x;
            out[1] = (float) near(y, py);
            out[2] = (float) near(z, pz);
            return;
        }
        double x1 = Math.atan2(r[7], r[8]);
        double y1 = Math.atan2(-r[6], cy);
        double z1 = Math.atan2(r[3], r[0]);
        // the other triple with the same matrix: (x + pi, pi - y, z + pi)
        double ax = near(x1, px), ay = near(y1, py), az = near(z1, pz);
        double bx = near(x1 + Math.PI, px), by = near(Math.PI - y1, py), bz = near(z1 + Math.PI, pz);
        double da = Math.abs(ax - px) + Math.abs(ay - py) + Math.abs(az - pz);
        double db = Math.abs(bx - px) + Math.abs(by - py) + Math.abs(bz - pz);
        if (db < da) {
            ax = bx;
            ay = by;
            az = bz;
        }
        out[0] = (float) ax;
        out[1] = (float) ay;
        out[2] = (float) az;
    }

    /** {@code a} plus a multiple of 2 pi, within pi of {@code ref}. */
    private static double near(double a, double ref) {
        return a - 2 * Math.PI * Math.rint((a - ref) / (2 * Math.PI));
    }

    /** c = a * b, row-major 3x3; c must not overlap a or b. */
    private static void mul(double[] a, double[] b, double[] c) {
        for (int r = 0; r < 3; r++) {
            for (int k = 0; k < 3; k++) {
                c[r * 3 + k] = a[r * 3] * b[k] + a[r * 3 + 1] * b[3 + k] + a[r * 3 + 2] * b[6 + k];
            }
        }
    }

    /** {@link #toEuler} from float angles for tests: matrix of (x, y, z), decomposed near (px, py, pz). */
    public static float[] roundTrip(float x, float y, float z, float px, float py, float pz) {
        double[] r = new double[9];
        toMatrix(x, y, z, r);
        float[] out = new float[3];
        toEuler(r, px, py, pz, out);
        return out;
    }
}
