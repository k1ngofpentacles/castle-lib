package dev.movingcastle.castlelib.rig.math;

/**
 * Rig lq-49: oriented boxes for the self-collision test. Pure (java.* only). A box is a {@code float[12]}: the centre
 * (0..2) and three half-edge vectors (3..5, 6..8, 9..11). The half-edges need not be orthogonal: an affine image of an
 * axis-aligned box (a non-uniform item scale after a rotation) is a parallelepiped, and the separating-axis test below
 * holds for any parallelepiped (its support radius along {@code n} is {@code sum |e_i . n|}).
 */
public final class RigObb {
    public static final int SIZE = 12;
    /** Depths at or below this (px) count as touching, not overlapping. */
    public static final float TOUCH = 1.0E-4F;

    private RigObb() {
    }

    /** The axis-aligned box [min, max] grown by {@code grow} on every side, into {@code out}. */
    public static void box(float minX, float minY, float minZ, float maxX, float maxY, float maxZ, float grow,
                           float[] out) {
        out[0] = (minX + maxX) * 0.5F;
        out[1] = (minY + maxY) * 0.5F;
        out[2] = (minZ + maxZ) * 0.5F;
        out[3] = (maxX - minX) * 0.5F + grow;
        out[4] = 0F;
        out[5] = 0F;
        out[6] = 0F;
        out[7] = (maxY - minY) * 0.5F + grow;
        out[8] = 0F;
        out[9] = 0F;
        out[10] = 0F;
        out[11] = (maxZ - minZ) * 0.5F + grow;
    }

    /**
     * {@code out = m * in} for an affine column-major {@code m16}: the centre as a point, the half-edges as vectors.
     * {@code in} and {@code out} may be the same array.
     */
    public static void transform(float[] m, float[] in, float[] out) {
        float x = in[0], y = in[1], z = in[2];
        out[0] = m[0] * x + m[4] * y + m[8] * z + m[12];
        out[1] = m[1] * x + m[5] * y + m[9] * z + m[13];
        out[2] = m[2] * x + m[6] * y + m[10] * z + m[14];
        for (int e = 3; e < SIZE; e += 3) {
            x = in[e];
            y = in[e + 1];
            z = in[e + 2];
            out[e] = m[0] * x + m[4] * y + m[8] * z;
            out[e + 1] = m[1] * x + m[5] * y + m[9] * z;
            out[e + 2] = m[2] * x + m[6] * y + m[10] * z;
        }
    }

    /** Multiplies centre and half-edges by {@code k} (block units to px). */
    public static void scale(float[] b, float k) {
        for (int i = 0; i < SIZE; i++) b[i] *= k;
    }

    /**
     * Separating-axis depth of {@code a} and {@code b}: the smallest overlap of their projections over the 15 candidate
     * axes (3 face normals of each, 9 edge cross products), in the boxes' length unit. Above {@link #TOUCH}: the boxes
     * overlap by at least that much along every axis; at or below: they touch or are apart (a negative value is a lower
     * bound of the gap along the best separating axis).
     */
    public static float depth(float[] a, float[] b) {
        float dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
        float best = Float.POSITIVE_INFINITY;
        // face normals of a and b
        for (int k = 0; k < 2; k++) {
            float[] o = k == 0 ? a : b;
            for (int i = 0; i < 3; i++) {
                int p = 3 + 3 * i, q = 3 + 3 * ((i + 1) % 3);
                float nx = o[p + 1] * o[q + 2] - o[p + 2] * o[q + 1];
                float ny = o[p + 2] * o[q] - o[p] * o[q + 2];
                float nz = o[p] * o[q + 1] - o[p + 1] * o[q];
                float d = axis(a, b, dx, dy, dz, nx, ny, nz);
                if (d < best) best = d;
            }
        }
        // edge cross products
        for (int i = 0; i < 3; i++) {
            int p = 3 + 3 * i;
            for (int j = 0; j < 3; j++) {
                int q = 3 + 3 * j;
                float nx = a[p + 1] * b[q + 2] - a[p + 2] * b[q + 1];
                float ny = a[p + 2] * b[q] - a[p] * b[q + 2];
                float nz = a[p] * b[q + 1] - a[p + 1] * b[q];
                float d = axis(a, b, dx, dy, dz, nx, ny, nz);
                if (d < best) best = d;
            }
        }
        return best;
    }

    /** True when {@link #depth} is above {@link #TOUCH}. */
    public static boolean overlaps(float[] a, float[] b) {
        return depth(a, b) > TOUCH;
    }

    /** Overlap along one axis (normalised), or +infinity for a degenerate axis (parallel edges). */
    private static float axis(float[] a, float[] b, float dx, float dy, float dz, float nx, float ny, float nz) {
        float len2 = nx * nx + ny * ny + nz * nz;
        if (len2 < 1.0E-10F) return Float.POSITIVE_INFINITY;
        float ra = radius(a, nx, ny, nz), rb = radius(b, nx, ny, nz);
        float dist = Math.abs(dx * nx + dy * ny + dz * nz);
        return (ra + rb - dist) / (float) Math.sqrt(len2);
    }

    private static float radius(float[] o, float nx, float ny, float nz) {
        return Math.abs(o[3] * nx + o[4] * ny + o[5] * nz) + Math.abs(o[6] * nx + o[7] * ny + o[8] * nz)
                + Math.abs(o[9] * nx + o[10] * ny + o[11] * nz);
    }
}
