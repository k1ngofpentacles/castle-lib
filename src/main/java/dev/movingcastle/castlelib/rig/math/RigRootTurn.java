package dev.movingcastle.castlelib.rig.math;

/**
 * PROVISIONAL(dodge-roll-v1), castle-lib 0.9.6.0: the root's rotation as ONE rotation, so a body can turn right over (a roll) and a
 * blend or a handover takes the short way round. Pure, allocation free after construction; one instance per entity and view
 * (it remembers the last Euler triple it wrote, so the next frame's triple is the nearest one).
 *
 * <p>The order is the draw's ({@link RigRootMath#matrix}): {@code R = Ry(yaw) * Rx(pitch) * Rz(-roll)}, angles in degrees as the
 * joint table gives them (the roll is negated on its way into the matrix, exactly as the draw does). A rotation here is
 * a quaternion of that product; {@code set} slerps (shortest arc) from the current rotation to a target by a weight, {@code add}
 * composes {@code current * added} (the added rotation is turned about the body's own, already turned, axes).
 * The Euler triple written back is the one of the (up to two) triples of the same rotation nearest the previous one, with
 * every angle reduced to -180..180.
 */
public final class RigRootTurn {
    private final double[] qa = new double[4], qb = new double[4], qc = new double[4], qd = new double[4];
    private final double[] prev = new double[3];
    private boolean hasPrev;

    /** The angle reduced to -180..180 (a multiple of 360 removed). */
    public static double wrap(double deg) {
        if (deg >= -180.0 && deg <= 180.0) return deg;
        double d = deg % 360.0;
        return d > 180.0 ? d - 360.0 : d < -180.0 ? d + 360.0 : d;
    }

    /** The last triple written (degrees), null before the first write. For tests. */
    public double[] last() {
        return hasPrev ? prev : null;
    }

    /** Forgets the remembered triple (the next write takes the nearest to 0). */
    public void reset() {
        hasPrev = false;
    }

    /**
     * PROVISIONAL(keys-beyond-stance): takes {@code other}'s remembered triple (none when {@code other} is null or has written nothing), so a replay of this
     * frame's root writes ({@code SliceKeyTurn}) picks the same Euler triples the real writer will.
     */
    public void copyFrom(RigRootTurn other) {
        if (other == null || !other.hasPrev) {
            hasPrev = false;
            return;
        }
        System.arraycopy(other.prev, 0, prev, 0, 3);
        hasPrev = true;
    }

    /**
     * {@code out} = the rotation {@code slerp(current, target, w)} as an Euler triple (yaw, pitch, roll degrees, each in -180..180), by the shortest arc.
     * Known edge: while {@code w} is partial, a target that passes exactly opposite the current rotation (180 degrees from it) flips the arc for one frame.
     * {@code w >= 1} writes the target's own triple (reduced) with no decomposition: a clip that owns the root keeps the triple it authored.
     */
    public void set(double cy, double cp, double cr, double ty, double tp, double tr, double w, double[] out) {
        if (w >= 1.0 - 1.0E-12) {
            out[0] = wrap(ty);
            out[1] = wrap(tp);
            out[2] = wrap(tr);
            remember(out);
            return;
        }
        quat(cy, cp, cr, qa);
        quat(ty, tp, tr, qb);
        double dot = qa[0] * qb[0] + qa[1] * qb[1] + qa[2] * qb[2] + qa[3] * qb[3];
        slerp(qa, qb, w, dot < 0 ? -1 : 1, qc);
        euler(qc, out);
    }

    /** {@code out} = the rotation {@code current * added} as an Euler triple (degrees, -180..180). */
    public void add(double cy, double cp, double cr, double dy, double dp, double dr, double[] out) {
        quat(cy, cp, cr, qa);
        quat(dy, dp, dr, qb);
        mul(qa, qb, qc);
        euler(qc, out);
    }

    private void remember(double[] t) {
        prev[0] = t[0];
        prev[1] = t[1];
        prev[2] = t[2];
        hasPrev = true;
    }

    /** q = Ry(yaw) * Rx(pitch) * Rz(-roll), unit, {w, x, y, z}. */
    static void quat(double yawDeg, double pitchDeg, double rollDeg, double[] q) {
        double a = Math.toRadians(yawDeg) * 0.5, b = Math.toRadians(pitchDeg) * 0.5, c = Math.toRadians(-rollDeg) * 0.5;
        double ca = Math.cos(a), sa = Math.sin(a), cb = Math.cos(b), sb = Math.sin(b), cc = Math.cos(c), sc = Math.sin(c);
        // qy = (ca, 0, sa, 0), qx = (cb, sb, 0, 0): qy * qx
        double w1 = ca * cb, x1 = ca * sb, y1 = sa * cb, z1 = -sa * sb;
        // (w1, x1, y1, z1) * qz, qz = (cc, 0, 0, sc)
        q[0] = w1 * cc - z1 * sc;
        q[1] = x1 * cc + y1 * sc;
        q[2] = y1 * cc - x1 * sc;
        q[3] = z1 * cc + w1 * sc;
    }

    private static void mul(double[] a, double[] b, double[] o) {
        o[0] = a[0] * b[0] - a[1] * b[1] - a[2] * b[2] - a[3] * b[3];
        o[1] = a[0] * b[1] + a[1] * b[0] + a[2] * b[3] - a[3] * b[2];
        o[2] = a[0] * b[2] - a[1] * b[3] + a[2] * b[0] + a[3] * b[1];
        o[3] = a[0] * b[3] + a[1] * b[2] - a[2] * b[1] + a[3] * b[0];
    }

    /** Slerp from {@code a} to {@code sgn * b} (sgn the sign that makes the dot positive: the shortest arc; the other sign: the long way round). */
    private static void slerp(double[] a, double[] b, double t, double sgn, double[] o) {
        double dot = (a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3]) * sgn;
        double ka, kb;
        if (dot > 0.9995 || dot < -0.9999999) { // nearly parallel (or the same rotation on the long arc): normalised lerp
            ka = 1 - t;
            kb = t * sgn;
        } else {
            double th = Math.acos(Math.max(-1.0, Math.min(1.0, dot))), s = Math.sin(th);
            ka = Math.sin((1 - t) * th) / s;
            kb = Math.sin(t * th) / s * sgn;
        }
        double n = 0;
        for (int i = 0; i < 4; i++) {
            o[i] = ka * a[i] + kb * b[i];
            n += o[i] * o[i];
        }
        if (n < 1.0E-18) { // the same rotation on the long arc, halfway: nothing to turn
            System.arraycopy(a, 0, o, 0, 4);
            return;
        }
        n = 1.0 / Math.sqrt(n);
        for (int i = 0; i < 4; i++) o[i] *= n;
    }

    /** The triple (yaw, pitch, roll degrees) of unit quaternion {@code q}: the nearest to the previous one, reduced, remembered. */
    private void euler(double[] q, double[] out) {
        double w = q[0], x = q[1], y = q[2], z = q[3];
        // the matrix entries of R = Ry(a) Rx(b) Rz(c) used: r00 = ca cc + sa sb sc, r01 = -ca sc + sa sb cc, r02 = sa cb,
        // r10 = cb sc, r11 = cb cc, r12 = -sb, r22 = ca cb  (c = -roll)
        double r00 = 1 - 2 * (y * y + z * z), r01 = 2 * (x * y - w * z), r02 = 2 * (x * z + w * y);
        double r10 = 2 * (x * y + w * z), r11 = 1 - 2 * (x * x + z * z), r12 = 2 * (y * z - w * x);
        double r22 = 1 - 2 * (x * x + y * y);
        double cb = Math.hypot(r02, r22);
        double a, b, c;
        double pa = hasPrev ? Math.toRadians(prev[0]) : 0, pb = hasPrev ? Math.toRadians(prev[1]) : 0, pc = hasPrev ? Math.toRadians(-prev[2]) : 0;
        if (cb < 1.0E-9) { // gimbal lock (pitch = +-90): only yaw -/+ roll is defined; keep the previous roll
            c = pc;
            if (r12 < 0) { // sb = +1
                b = Math.PI / 2;
                a = c + Math.atan2(r01, r00);
            } else {
                b = -Math.PI / 2;
                a = Math.atan2(-r01, r00) - c;
            }
            out[0] = wrap(Math.toDegrees(near(a, pa)));
            out[1] = wrap(Math.toDegrees(near(b, pb)));
            out[2] = wrap(-Math.toDegrees(near(c, pc)));
        } else {
            a = Math.atan2(r02, r22);
            b = Math.atan2(-r12, cb);
            c = Math.atan2(r10, r11);
            double a1 = near(a, pa), b1 = near(b, pb), c1 = near(c, pc);
            double a2 = near(a + Math.PI, pa), b2 = near(Math.PI - b, pb), c2 = near(c + Math.PI, pc);
            double d1 = Math.abs(a1 - pa) + Math.abs(b1 - pb) + Math.abs(c1 - pc);
            double d2 = Math.abs(a2 - pa) + Math.abs(b2 - pb) + Math.abs(c2 - pc);
            if (d2 < d1) {
                a1 = a2;
                b1 = b2;
                c1 = c2;
            }
            out[0] = wrap(Math.toDegrees(a1));
            out[1] = wrap(Math.toDegrees(b1));
            out[2] = wrap(-Math.toDegrees(c1));
        }
        remember(out);
    }

    /** {@code a} plus a multiple of 2 pi, within pi of {@code ref}. */
    private static double near(double a, double ref) {
        return a - 2 * Math.PI * Math.rint((a - ref) / (2 * Math.PI));
    }
}
