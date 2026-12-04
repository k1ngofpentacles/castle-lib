package dev.movingcastle.castlelib.rig.anim;

/**
 * lq-379 part b, PROVISIONAL(fp-body-fov): sheet 0's "A", the squeeze (cast-refresh README:53-58, the generator's
 * {@code bodyview.py:30-49}). The own body is drawn from the true eye at the game's field of view; within {@link #TRUE_DEG}
 * of the line of sight it is exactly as the world is, further out its angle from the line of sight is squeezed:
 * {@code shown = a + k (angle - a)}. Pure (plain doubles, no JOML), so it loads on any side.
 *
 * <p>A view-space point (camera at the origin looking along -z) at true angle {@code t = atan2(hypot(x, y), -z)} moves to the
 * screen spot of angle {@code t'} at the same view depth: x and y scale by {@code tan(t') / tan(t)}, z is kept (the depth buffer
 * and the near plane stay right). A point at {@code t <= a} and a point behind the eye are unchanged.
 */
public final class AnimBodySqueeze {
    /** PROVISIONAL(fp-body-fov): the angle from the line of sight kept exactly, degrees (the sketch's {@code "true": 20.0}). */
    public static final double TRUE_DEG = 20.0;
    /** PROVISIONAL(fp-body-fov): the slope past it (the sketch's {@code "slope": 0.5}). */
    public static final double SLOPE = 0.5;

    private static final double A = Math.toRadians(TRUE_DEG);
    /** Angles at or past this are not mapped (the tangent blows up; nothing of the own body is drawn that far out). */
    private static final double LIMIT = Math.toRadians(89.0);

    private AnimBodySqueeze() {
    }

    /** The shown angle for a true angle (radians), {@code t <= a} unchanged. */
    public static double squeezed(double t) {
        return t <= A ? t : A + SLOPE * (t - A);
    }

    /** The true angle that shows at angle {@code ts} (radians), the inverse of {@link #squeezed}. */
    public static double unsqueezed(double ts) {
        return ts <= A ? ts : A + (ts - A) / SLOPE;
    }

    /** Squeezes a view-space point {@code v} in place (x, y, z). True when it moved. */
    public static boolean apply(double[] v) {
        return map(v, true);
    }

    /** Its inverse: the true view-space point that shows where {@code v} is drawn. True when it moved. */
    public static boolean invert(double[] v) {
        return map(v, false);
    }

    private static boolean map(double[] v, boolean forward) {
        double z = -v[2];
        if (!(z > 0.0)) return false; // behind the eye or on its plane
        double rho = Math.hypot(v[0], v[1]);
        if (rho < 1e-9) return false;
        double t = Math.atan2(rho, z);
        if (t <= A || t >= LIMIT) return false;
        double ts = forward ? squeezed(t) : unsqueezed(t);
        if (ts >= LIMIT) return false;
        double k = Math.tan(ts) / Math.tan(t);
        v[0] *= k;
        v[1] *= k;
        return true;
    }

    /** Float form for the vertex hook: squeezes (x, y, z) in {@code v} in place. Same maths as {@link #apply}. */
    public static void applyF(float[] v) {
        double z = -v[2];
        if (!(z > 0.0f)) return;
        double rho = Math.hypot(v[0], v[1]);
        if (rho < 1e-9) return;
        double t = Math.atan2(rho, z);
        if (t <= A || t >= LIMIT) return;
        double k = Math.tan(A + SLOPE * (t - A)) / Math.tan(t);
        v[0] = (float) (v[0] * k);
        v[1] = (float) (v[1] * k);
    }
}
