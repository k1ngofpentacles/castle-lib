package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;

/**
 * Smooth joints part 6 (spec section 5, reference {@code tools/rig/zones.py seat_values / seat / swing_twist}): the pure
 * maths of a seated limb root. No Minecraft classes, no allocation in the per-frame methods.
 *
 * <p>Seat values live on the limb's hinge array at hinge {@link #HINGE} (floats {@link #FLOAT_AT}..+2): swing x, swing z,
 * twist in radians, the swing as the vector {@code (A ux, A uz)} the {@code zones.py} fan takes as its bend. The mesh
 * draws the vertices in the part's own frame, which the pose stack then turns by the whole {@code Q}; so a vertex of the
 * seated mesh is {@code Ry(-tw) R(-A) fan(p)} (far side: where vanilla puts it; root side turned back; the twist ramp of
 * the shoulder / hip span keeps the cap in the socket frame).
 */
public final class RigSeatMath {
    /** The hinge index of the three seat floats (the last of the six: no humanoid chain has more than four). */
    public static final int HINGE = 5;
    public static final int FLOAT_AT = HINGE * 3;
    /** PROVISIONAL(smooth-joints): the cap on absorbed swing, as a share of the crease limit (zones.py SEAT_CAP). */
    public static final float SEAT_CAP = 0.95F;
    private static final double EPS = 1.0E-9;

    private RigSeatMath() {
    }

    /** The {@code rig_seats} option's switch (pure): always = on, posed = on only when a pose touched the model, off = never. */
    public static boolean active(String mode, boolean posed) {
        if ("off".equals(mode)) return false;
        return !"posed".equals(mode) || posed;
    }

    // ------------------------------------------------------------------------------------------ split and values

    /** swing-twist of a rotation matrix (row-major 3x3): out = {sigma rad (signed), ux, uz, twist rad}. */
    public static void split(double[] r, double[] out) {
        double w, x, y, z;
        double t = r[0] + r[4] + r[8];
        if (t > 0) {
            double s = Math.sqrt(t + 1) * 2;
            w = s / 4;
            x = (r[7] - r[5]) / s;
            y = (r[2] - r[6]) / s;
            z = (r[3] - r[1]) / s;
        } else if (r[0] > r[4] && r[0] > r[8]) {
            double s = Math.sqrt(1 + r[0] - r[4] - r[8]) * 2;
            w = (r[7] - r[5]) / s;
            x = s / 4;
            y = (r[1] + r[3]) / s;
            z = (r[2] + r[6]) / s;
        } else if (r[4] > r[8]) {
            double s = Math.sqrt(1 + r[4] - r[0] - r[8]) * 2;
            w = (r[2] - r[6]) / s;
            x = (r[1] + r[3]) / s;
            y = s / 4;
            z = (r[5] + r[7]) / s;
        } else {
            double s = Math.sqrt(1 + r[8] - r[0] - r[4]) * 2;
            w = (r[3] - r[1]) / s;
            x = (r[2] + r[6]) / s;
            y = (r[5] + r[7]) / s;
            z = s / 4;
        }
        double tn = Math.hypot(w, y);
        double tw = 1, ty = 0;
        if (tn > EPS) {
            tw = w / tn;
            ty = y / tn;
        }
        // sw = q * conj(tq), tq = (tw, 0, ty, 0)
        // quaternion product q * (tw, 0, -ty, 0): (w,x,y,z) * (a, 0, b, 0), b = -ty
        double a = tw, b = -ty;
        double sw0 = w * a - y * b;
        double swx = x * a - z * b;
        double swz = x * b + z * a;
        double sv = Math.hypot(swx, swz);
        double sigma = 2 * Math.atan2(sv, sw0);
        if (sigma > Math.PI) sigma -= 2 * Math.PI;
        out[0] = sigma;
        out[1] = sv > EPS ? swx / sv : 1;
        out[2] = sv > EPS ? swz / sv : 0;
        out[3] = 2 * Math.atan2(ty, tw);
    }

    public static double smoothstep(double lo, double hi, double x) {
        if (hi <= lo) return x >= hi ? 1 : 0;
        double t = Math.min(1, Math.max(0, (x - lo) / (hi - lo)));
        return t * t * (3 - 2 * t);
    }

    /** zones.py snap: a multiple of {@code step}, halves away from zero. */
    public static double snap(double value, double step) {
        if (step <= 0) return value;
        double q = Math.abs(value) / step;
        double r = Math.floor(q + 0.5);
        return r == 0 ? 0 : Math.copySign(r * step, value);
    }

    /**
     * Spec section 5 steps 3, 4 and 7: the three stored values from a split. {@code box} = the limb's chain box
     * {@code {minX, maxX, minZ, maxZ}}. Writes {@code out = {sx, sz, tw}} in RADIANS (the snapped degrees converted).
     * Below the dead band, or with {@code weight} 0, all three are exactly 0.
     */
    public static void values(RigJoints.Seat cfg, float minX, float maxX, float minZ, float maxZ, double sigma, double ux,
                              double uz, double twist, double weight, float[] out) {
        double sig = Math.abs(Math.toDegrees(sigma));
        if (sigma < 0) {
            ux = -ux;
            uz = -uz;
        }
        double g = smoothstep(cfg.deadBandFromDeg(), cfg.deadBandToDeg(), sig);
        if (g <= 0 || weight <= 0) {
            out[0] = out[1] = out[2] = 0F;
            return;
        }
        double nx = -uz, nz = ux;
        double rIn = Math.max(Math.max(minX * nx + minZ * nz, minX * nx + maxZ * nz),
                Math.max(maxX * nx + minZ * nz, maxX * nx + maxZ * nz));
        double hr = cfg.rootPx(), hf = cfg.farPx();
        double limit = Math.toDegrees(hr > 0 ? 2 * Math.atan2(hr, rIn) : Math.atan2(hf, rIn));
        double cap = SEAT_CAP * limit;
        double a0 = cfg.absorbFromDeg(), a1 = cfg.absorbToDeg();
        double a = sig <= a0 ? sig : a0 + (a1 - a0) * (1 - Math.exp(-(sig - a0) / (a1 - a0)));
        a = Math.min(a, cap);
        double aDeg = weight * g * a;
        double step = cfg.snapDeg();
        out[0] = (float) Math.toRadians(snap(aDeg * ux, step));
        out[1] = (float) Math.toRadians(snap(aDeg * uz, step));
        out[2] = (float) Math.toRadians(snap(weight * g * Math.toDegrees(twist), step));
    }

    // ------------------------------------------------------------------------------------------ the mesh

    /**
     * The seat on a deformed mesh, in place: {@code moved} holds the positions after the hinge deform, {@code rest} the
     * mesh's rest positions (their y places a vertex in the zone), {@code geom} = {@code {rootPx, farPx, spanFrom,
     * spanTo}} of the seat. A vertex takes the twist ramp, then by its rest height: root side as is, the zone's ring
     * its share of the swing (outside corners) or the crease point (inside corners), the far side the whole swing; then
     * the whole limb is turned back by the swing and the twist (the far side lands where vanilla puts it).
     */
    public static void apply(float[] moved, float[] rest, int count, float[] geom, float sx, float sz, float tw) {
        double th = Math.hypot(sx, sz);
        boolean swing = th > 1.0E-6;
        double ux = swing ? sx / th : 1, uz = swing ? sz / th : 0;
        double hr = geom[0], hf = geom[1], from = geom[2], to = geom[3];
        double zoneLen = hr + hf;
        double tanHalf = swing ? Math.tan(Math.min(th / 2, Math.PI / 2 - 1.0E-9)) : 0;
        double ct = Math.cos(th), st = Math.sin(th);
        double cb = ct, sb = -st;           // the turn back: R(-th)
        double ctw = Math.cos(tw), stw = Math.sin(tw);
        for (int v = 0; v < count; v++) {
            int p = v * 3;
            double x = moved[p], y = moved[p + 1], z = moved[p + 2], yr = rest[p + 1];
            double r = to <= from ? (yr >= to ? 1 : 0) : Math.min(1, Math.max(0, (yr - from) / (to - from)));
            if (yr >= hf - 1.0E-4) {
                // past the zone the swing turns and then turns back: nothing; the twist ramp leaves Ry(-tw (1 - r)).
                // Exactly where vanilla puts the vertex when the ramp is complete (or there is no twist): untouched.
                if (tw == 0F || r >= 1) continue;
                double a = -tw * (1 - r), ca = Math.cos(a), sa = Math.sin(a);
                moved[p] = (float) (ca * x + sa * z);
                moved[p + 2] = (float) (-sa * x + ca * z);
                continue;
            }
            if (tw != 0F && r != 0) {
                double c = Math.cos(tw * r), s = Math.sin(tw * r);
                double nx = c * x + s * z;
                z = -s * x + c * z;
                x = nx;
            }
            if (swing) {
                if (yr > -hr + 1.0E-4) {
                    double share = (yr + hr) / zoneLen;
                    double s = x * uz - z * ux; // -(p . n), n = (-uz, ux): positive outside the bend
                    if (s >= -1.0E-12) {
                        double[] q = turn(x, y, z, ux, uz, Math.cos(share * th), Math.sin(share * th));
                        x = q[0];
                        y = q[1];
                        z = q[2];
                    } else {
                        y = -Math.min(hr, -s * tanHalf);
                    }
                }
                double[] q = turn(x, y, z, ux, uz, cb, sb);
                x = q[0];
                y = q[1];
                z = q[2];
            }
            if (tw != 0F) { // Ry(-tw): x' = c x - s z, z' = s x + c z
                double nx = ctw * x - stw * z;
                z = stw * x + ctw * z;
                x = nx;
            }
            moved[p] = (float) x;
            moved[p + 1] = (float) y;
            moved[p + 2] = (float) z;
        }
    }

    private static final double[] TURN = new double[3];

    /** Rodrigues about the unit axis (ux, 0, uz) through the origin; the shared result array (render thread, not reentrant). */
    private static double[] turn(double x, double y, double z, double ux, double uz, double c, double s) {
        double k = 1 - c;
        double kv = ux * x + uz * z;
        TURN[0] = x * c + (-uz * y) * s + ux * kv * k;
        TURN[1] = y * c + (uz * x - ux * z) * s;
        TURN[2] = z * c + (ux * y) * s + uz * kv * k;
        return TURN;
    }
}
