/*
 * Adapted from Bendable Cuboids (MIT, Copyright (c) 2022 KosmX); changed by k1ngofpentacles: the hinge rotation of
 * BendUtil.applyBendToMatrix (translate to the hinge, rotateX, translate back) and BendableCuboid.applyBend's epsilon,
 * generalised to a chain of hinge planes at any y, a two-component bend (x and z) and a twist of the far side;
 * plane vertices take half of their hinge; matrices composed in plain floats with no allocation; no Minecraft classes.
 * Licence: licenses/bendable-cuboids.txt.
 */
package dev.movingcastle.castlelib.rig.math;

/**
 * Pure hinge maths for the joint rig (T0). JOML and java.* only.
 *
 * <p>Parameters are a {@code float[]} of three values per hinge, root out: {@code bendX, bendZ, twist} (radians; the
 * joints.json channels). Hinge {@code i} applied to a point: first {@code twist} about the long (Y) axis through the part
 * centre, then the bend: one rotation by sqrt(bendX^2 + bendZ^2) about the horizontal axis (bendX, 0, bendZ) through the
 * hinge point (bendX alone = a turn about the hinge's x axis, bendZ alone = about its z axis). Elbows and knees pass
 * bendZ 0 (card R4, the caller's rule); the mirror for the left side is the caller's too. A point in
 * segment {@code k} gets hinge {@code k-1} first, then {@code k-2}, ... down to hinge 0 (the far end in): for an arm's
 * hand, wrist bend, then the elbow twist (forearm pronation, which carries forearm and hand), then the elbow bend.
 * A vertex on hinge plane {@code i} takes half of that hinge's bend and twist, then the full hinges below it.
 *
 * <p>Signs (fixed by the castlelib_rig_ tests): a negative bendX swings a far-low end (arm, leg) toward -Z, vanilla's
 * forward; a positive bendX swings a far-high end (waist) toward -Z. A positive bendZ swings a far-low end toward -X
 * (a far-high end toward +X).
 * Bend and twist below {@link #EPSILON} count as 0 (Bendable Cuboids' threshold); all zero returns an exact copy.
 */
public final class RigMath {
    /** Angles below this (radians) count as 0, as in Bendable Cuboids' applyBend. */
    public static final float EPSILON = 0.0001F;
    /** Distance (pixels) within which a vertex counts as on a hinge plane. */
    public static final float PLANE_EPSILON = 0.0001F;
    /** Size of the work array {@link #deform(float[], float[], int, RigChain, float[], float[])} needs. */
    public static final int WORK_SIZE = 12 * (2 * RigChain.MAX_HINGES + 2);

    private static final ThreadLocal<float[]> WORK = ThreadLocal.withInitial(() -> new float[WORK_SIZE]);

    private RigMath() {
    }

    /** {@link #deform(float[], float[], int, RigChain, float[], float[])} with a per-thread work array. */
    public static void deform(float[] in, float[] out, int count, RigChain chain, float[] params) {
        deform(in, out, count, chain, params, WORK.get());
    }

    /**
     * Moves {@code count} xyz positions of the straight cube into the posed cube. {@code in} and {@code out} may be the
     * same array. {@code work} is at least {@link #WORK_SIZE} long; nothing is allocated.
     */
    public static void deform(float[] in, float[] out, int count, RigChain chain, float[] params, float[] work) {
        int n = chain.hingeCount();
        if (isStraight(n, params)) {
            if (in != out) System.arraycopy(in, 0, out, 0, count * 3);
            return;
        }
        // work slots of 12 (row-major 3x4 affine): 0..n = full matrix of segment k; MAX_HINGES+1+i = plane i; last = temp
        int planeBase = (RigChain.MAX_HINGES + 1) * 12;
        int temp = WORK_SIZE - 12;
        identity(work, 0);
        for (int i = 0; i < n; i++) {
            float bx = angle(params[3 * i]);
            float bz = angle(params[3 * i + 1]);
            float twist = angle(params[3 * i + 2]);
            float hy = chain.hingeY(i);
            hinge(chain.centreX, hy, chain.centreZ, bx * 0.5F, bz * 0.5F, twist * 0.5F, work, temp);
            mul(work, i * 12, work, temp, work, planeBase + i * 12);
            hinge(chain.centreX, hy, chain.centreZ, bx, bz, twist, work, temp);
            mul(work, i * 12, work, temp, work, (i + 1) * 12);
        }
        for (int v = 0; v < count; v++) {
            int p = v * 3;
            float x = in[p], y = in[p + 1], z = in[p + 2];
            int slot = 0;
            for (int i = 0; i < n; i++) {
                float d = chain.past(i, y);
                if (d > PLANE_EPSILON) {
                    slot = (i + 1) * 12;
                } else {
                    if (d >= -PLANE_EPSILON) slot = planeBase + i * 12;
                    break;
                }
            }
            out[p] = work[slot] * x + work[slot + 1] * y + work[slot + 2] * z + work[slot + 3];
            out[p + 1] = work[slot + 4] * x + work[slot + 5] * y + work[slot + 6] * z + work[slot + 7];
            out[p + 2] = work[slot + 8] * x + work[slot + 9] * y + work[slot + 10] * z + work[slot + 11];
        }
    }

    /** {@link #farFrame(RigChain, int, float[], float[], float[])} with a per-thread work array. */
    public static void farFrame(RigChain chain, int segment, float[] params, float[] m16) {
        farFrame(chain, segment, params, m16, WORK.get());
    }

    /**
     * The 4x4 column-major matrix that carries a point fixed to {@code segment} (0 = root; {@code hingeCount()} = far end,
     * the hand on an arm) from straight to posed space: the same transform {@link #deform} gives that segment's vertices.
     */
    public static void farFrame(RigChain chain, int segment, float[] params, float[] m16, float[] work) {
        if (segment < 0 || segment > chain.hingeCount()) throw new IllegalArgumentException("segment " + segment);
        int temp = WORK_SIZE - 12;
        identity(work, 0);
        for (int i = 0; i < segment; i++) {
            hinge(chain.centreX, chain.hingeY(i), chain.centreZ, angle(params[3 * i]), angle(params[3 * i + 1]),
                    angle(params[3 * i + 2]), work, temp);
            mul(work, 0, work, temp, work, 12);
            System.arraycopy(work, 12, work, 0, 12);
        }
        m16[0] = work[0];
        m16[1] = work[4];
        m16[2] = work[8];
        m16[3] = 0F;
        m16[4] = work[1];
        m16[5] = work[5];
        m16[6] = work[9];
        m16[7] = 0F;
        m16[8] = work[2];
        m16[9] = work[6];
        m16[10] = work[10];
        m16[11] = 0F;
        m16[12] = work[3];
        m16[13] = work[7];
        m16[14] = work[11];
        m16[15] = 1F;
    }

    /** True when every bend and twist of the chain is below {@link #EPSILON}: the straight cube, vanilla's path. */
    public static boolean isStraight(RigChain chain, float[] params) {
        return isStraight(chain.hingeCount(), params);
    }

    private static boolean isStraight(int n, float[] params) {
        for (int i = 0; i < n; i++) {
            if (angle(params[3 * i]) != 0F || angle(params[3 * i + 1]) != 0F || angle(params[3 * i + 2]) != 0F)
                return false;
        }
        return true;
    }

    private static float angle(float a) {
        return Math.abs(a) < EPSILON ? 0F : a;
    }

    private static void identity(float[] m, int o) {
        for (int i = 0; i < 12; i++) m[o + i] = 0F;
        m[o] = 1F;
        m[o + 5] = 1F;
        m[o + 10] = 1F;
    }

    /**
     * Hinge affine through (hx, hy, hz): A = R(bendX, bendZ) * Ry(twist); translation h - A h. Row-major 3x4.
     * R is Rodrigues' formula: angle sqrt(bendX^2 + bendZ^2) about the unit axis (bendX, 0, bendZ) / angle; with bendZ 0 it
     * equals JOML rotateX(bendX), with bendX 0 rotateZ(bendZ).
     */
    private static void hinge(float hx, float hy, float hz, float bx, float bz, float twist, float[] o, int off) {
        float bend = (float) Math.sqrt(bx * bx + bz * bz);
        float ux = 1F, uz = 0F;
        if (bend > 0F) {
            ux = bx / bend;
            uz = bz / bend;
        }
        float cb = (float) Math.cos(bend), sb = (float) Math.sin(bend);
        float k = 1F - cb;
        float r00 = cb + k * ux * ux, r01 = -sb * uz, r02 = k * ux * uz;
        float r10 = sb * uz, r11 = cb, r12 = -sb * ux;
        float r20 = k * ux * uz, r21 = sb * ux, r22 = cb + k * uz * uz;
        float ct = (float) Math.cos(twist), st = (float) Math.sin(twist);
        // Ry(t) as in JOML rotateY: x' = c x + s z, z' = -s x + c z
        float a00 = r00 * ct - r02 * st, a01 = r01, a02 = r00 * st + r02 * ct;
        float a10 = r10 * ct - r12 * st, a11 = r11, a12 = r10 * st + r12 * ct;
        float a20 = r20 * ct - r22 * st, a21 = r21, a22 = r20 * st + r22 * ct;
        o[off] = a00;
        o[off + 1] = a01;
        o[off + 2] = a02;
        o[off + 3] = hx - (a00 * hx + a01 * hy + a02 * hz);
        o[off + 4] = a10;
        o[off + 5] = a11;
        o[off + 6] = a12;
        o[off + 7] = hy - (a10 * hx + a11 * hy + a12 * hz);
        o[off + 8] = a20;
        o[off + 9] = a21;
        o[off + 10] = a22;
        o[off + 11] = hz - (a20 * hx + a21 * hy + a22 * hz);
    }

    /** c = a * b for row-major 3x4 affines; c must not overlap a or b. */
    private static void mul(float[] a, int ao, float[] b, int bo, float[] c, int co) {
        for (int r = 0; r < 3; r++) {
            float a0 = a[ao + r * 4], a1 = a[ao + r * 4 + 1], a2 = a[ao + r * 4 + 2], a3 = a[ao + r * 4 + 3];
            c[co + r * 4] = a0 * b[bo] + a1 * b[bo + 4] + a2 * b[bo + 8];
            c[co + r * 4 + 1] = a0 * b[bo + 1] + a1 * b[bo + 5] + a2 * b[bo + 9];
            c[co + r * 4 + 2] = a0 * b[bo + 2] + a1 * b[bo + 6] + a2 * b[bo + 10];
            c[co + r * 4 + 3] = a0 * b[bo + 3] + a1 * b[bo + 7] + a2 * b[bo + 11] + a3;
        }
    }
}
