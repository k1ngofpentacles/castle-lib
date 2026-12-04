package dev.movingcastle.castlelib.rig.math;

/**
 * Rig lq-47 fix: the vanilla first-person arm chain as pure math, for tests and for deciding the first-person shoulder
 * mapping. {@code ItemInHandRenderer.renderPlayerArm} (NeoForge 21.1.265 sources :241-266, empty hand, no swing, no
 * equip progress): {@code translate(f*0.64, -0.6, -0.72)}, {@code rotY(f*45)}, {@code translate(f*-1, 3.6, 3.5)},
 * {@code rotZ(f*120)}, {@code rotX(200)}, {@code rotY(f*-135)}, {@code translate(f*5.6, 0, 0)}; then the arm part's
 * {@code translateAndRotate} (pivot {@code (-5f, 2, 0)} px, {@code rotationZYX(zRot, yRot, xRot)}), then the elbow hinge
 * at y 4.2 px (joints.json elbow.hinge_px) turning the far segment by {@code bend_x} about the part's x axis. f = 1 right arm, -1 left.
 *
 * <p>Result: the hand tip (cube x centre {@code -f} px, y 10 px, z 0) in hand-pass view space, blocks, camera at the
 * origin looking along -z, y up. The bobbing and swing terms of the hand pass are left out (identity at rest).
 */
public final class RigFirstPersonArm {
    private RigFirstPersonArm() {
    }

    /** The elbow's height below the part pivot, px: a test ties it to joints.json {@code elbow.hinge_px}. */
    public static final double ELBOW_PX = 4.2;
    /** The hand tip's height below the part pivot, px (the arm cube's far end): a test ties it to the table's cube (y 10). */
    public static final double TIP_PX = 10.0;

    /** Hand tip in view space; angles in degrees ({@code xRot}, {@code yRot}, {@code zRot} as the part's channels). */
    public static double[] handTip(boolean right, double xRotDeg, double yRotDeg, double zRotDeg, double elbowBendXDeg) {
        return handTip(right, xRotDeg, yRotDeg, zRotDeg, elbowBendXDeg, ELBOW_PX, TIP_PX);
    }

    /** {@link #handTip(boolean, double, double, double, double)} with the elbow and the tip at {@code elbowPx} and {@code tipPx} below the pivot. */
    public static double[] handTip(boolean right, double xRotDeg, double yRotDeg, double zRotDeg, double elbowBendXDeg,
                                   double elbowPx, double tipPx) {
        double f = right ? 1.0 : -1.0;
        double[] m = translation(f * 0.64, -0.6, -0.72);
        m = mul(m, rotY(f * 45));
        m = mul(m, translation(f * -1.0, 3.6, 3.5));
        m = mul(m, rotZ(f * 120));
        m = mul(m, rotX(200));
        m = mul(m, rotY(f * -135));
        m = mul(m, translation(f * 5.6, 0, 0));
        m = mul(m, translation(-5 * f / 16.0, 2 / 16.0, 0));
        m = mul(m, mul(rotZ(zRotDeg), mul(rotY(yRotDeg), rotX(xRotDeg))));
        m = mul(m, translation(-f / 16.0, elbowPx / 16.0, 0));
        m = mul(m, rotX(elbowBendXDeg));
        return apply(m, 0, (tipPx - elbowPx) / 16.0, 0);
    }

    /** Perspective position on screen: {@code (x / -z, y / -z)}; the frame edge is at |y| = tan(fov / 2). */
    public static double[] screen(double[] view) {
        return new double[]{view[0] / -view[2], view[1] / -view[2]};
    }

    private static double[] translation(double x, double y, double z) {
        return new double[]{1, 0, 0, x, 0, 1, 0, y, 0, 0, 1, z, 0, 0, 0, 1};
    }

    private static double[] rotX(double deg) {
        double c = Math.cos(Math.toRadians(deg)), s = Math.sin(Math.toRadians(deg));
        return new double[]{1, 0, 0, 0, 0, c, -s, 0, 0, s, c, 0, 0, 0, 0, 1};
    }

    private static double[] rotY(double deg) {
        double c = Math.cos(Math.toRadians(deg)), s = Math.sin(Math.toRadians(deg));
        return new double[]{c, 0, s, 0, 0, 1, 0, 0, -s, 0, c, 0, 0, 0, 0, 1};
    }

    private static double[] rotZ(double deg) {
        double c = Math.cos(Math.toRadians(deg)), s = Math.sin(Math.toRadians(deg));
        return new double[]{c, -s, 0, 0, s, c, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    }

    private static double[] mul(double[] a, double[] b) {
        double[] r = new double[16];
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                double s = 0;
                for (int k = 0; k < 4; k++) s += a[i * 4 + k] * b[k * 4 + j];
                r[i * 4 + j] = s;
            }
        }
        return r;
    }

    private static double[] apply(double[] m, double x, double y, double z) {
        return new double[]{
                m[0] * x + m[1] * y + m[2] * z + m[3],
                m[4] * x + m[5] * y + m[6] * z + m[7],
                m[8] * x + m[9] * y + m[10] * z + m[11]};
    }
}
