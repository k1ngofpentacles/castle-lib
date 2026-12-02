package dev.movingcastle.castlelib.rig.math;

/**
 * Rig lq-49 fix (tight boxes): fits a held item's geometry with up to {@link #MAX_SEGMENTS} oriented boxes. Pure
 * (java.* only); runs once per (model, hand), so it allocates freely.
 *
 * <p>The frame is the principal frame of the vertex cloud (PCA: 3x3 covariance, cyclic Jacobi), the first axis the
 * longest. The geometry is cut into equal slabs along that axis and each slab's part is boxed in the same frame (empty
 * slabs are dropped): a diagonal sword becomes a thin line of boxes, a mace a shaft plus a head, a shield one slab.
 *
 * <p>Input is polygons ({@code perPoly} consecutive vertices each; 4 for quads, 1 for loose points). A slab's box holds
 * every vertex inside the slab and every point where a polygon edge crosses a slab plane, so a convex polygon that spans
 * a slab without a vertex in it is still boxed there (a long shaft quad fills every slab it passes).
 */
public final class RigObbFit {
    public static final int MAX_SEGMENTS = 4;
    /** Smallest half-edge written (input units): a flat cloud keeps three non-zero edges, so every SAT axis exists. */
    public static final float MIN_HALF = 1.0E-4F;
    private static final int SWEEPS = 32;

    private RigObbFit() {
    }

    /**
     * Fits {@code count} vertices ({@code xyz} flat, grouped in polygons of {@code perPoly}) with up to {@code segments}
     * boxes; returns {@code 12 * k} floats ({@link RigObb} layout, k >= 1), or null when there are no vertices.
     */
    public static float[] fit(float[] xyz, int count, int perPoly, int segments) {
        if (count <= 0) return null;
        perPoly = Math.max(1, perPoly);
        segments = Math.max(1, Math.min(MAX_SEGMENTS, segments));
        if (perPoly > 1 && segments > 1) {
            float[] parts = fitParts(xyz, count, perPoly, segments);
            if (parts != null) return parts;
        }
        return fitCloud(xyz, count, perPoly, segments);
    }

    /**
     * Fix 2 (the shield): a model made of separate pieces (polygons joined only where they share a vertex) with 2 to
     * {@code segments} pieces is fitted piece by piece: one box each, the spare segments going to the piece longest
     * along its own first axis as slabs. Without this, a shield's plate and its handle (ShieldModel.createLayer: two
     * cubes, the handle 6 px deep behind the 12 x 22 px plate) shared slabs along the plate's long axis, and the two
     * middle slabs boxed the handle's depth over the plate's whole width: a phantom block reaching the face side of
     * the arm. Returns null when the model is one piece or has more pieces than segments (the caller fits the whole).
     */
    static float[] fitParts(float[] xyz, int count, int perPoly, int segments) {
        int polys = (count + perPoly - 1) / perPoly;
        int[] parent = new int[polys];
        for (int i = 0; i < polys; i++) parent[i] = i;
        java.util.HashMap<Long, Integer> seen = new java.util.HashMap<>();
        for (int v = 0; v < count; v++) {
            long key = key(xyz[3 * v], xyz[3 * v + 1], xyz[3 * v + 2]);
            Integer other = seen.putIfAbsent(key, v / perPoly);
            if (other != null) union(parent, other, v / perPoly);
        }
        int[] root = new int[polys];
        int pieces = 0;
        int[] pieceOf = new int[polys];
        java.util.Arrays.fill(root, -1);
        for (int i = 0; i < polys; i++) {
            int r = find(parent, i);
            if (root[r] < 0) root[r] = pieces++;
            pieceOf[i] = root[r];
        }
        if (pieces < 2 || pieces > segments) return null;
        float[][] pts = new float[pieces][];
        int[] n = new int[pieces];
        for (int i = 0; i < polys; i++) n[pieceOf[i]] += Math.min(perPoly, count - i * perPoly);
        for (int p = 0; p < pieces; p++) pts[p] = new float[3 * n[p]];
        java.util.Arrays.fill(n, 0);
        for (int i = 0; i < polys; i++) {
            int p = pieceOf[i];
            int len = Math.min(perPoly, count - i * perPoly);
            System.arraycopy(xyz, 3 * i * perPoly, pts[p], 3 * n[p], 3 * len);
            n[p] += len;
        }
        // the spare segments go to the piece with the longest extent along its own first axis
        float[][] one = new float[pieces][];
        int longest = 0;
        float best = -1F;
        for (int p = 0; p < pieces; p++) {
            one[p] = fitCloud(pts[p], n[p], perPoly, 1);
            float len = (float) Math.sqrt(one[p][3] * one[p][3] + one[p][4] * one[p][4] + one[p][5] * one[p][5]);
            if (len > best) {
                best = len;
                longest = p;
            }
        }
        one[longest] = fitCloud(pts[longest], n[longest], perPoly, segments - pieces + 1);
        int total = 0;
        for (float[] f : one) total += f.length;
        float[] out = new float[total];
        int o = 0;
        for (float[] f : one) {
            System.arraycopy(f, 0, out, o, f.length);
            o += f.length;
        }
        return out;
    }

    /** A vertex key quantised to 1/4096 of the input unit (1/256 px in block units): shared corners match. */
    private static long key(float x, float y, float z) {
        long a = Math.round(x * 4096.0) & 0x1FFFFF, b = Math.round(y * 4096.0) & 0x1FFFFF, c = Math.round(z * 4096.0) & 0x1FFFFF;
        return (a << 42) | (b << 21) | c;
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a), rb = find(parent, b);
        if (ra != rb) parent[ra] = rb;
    }

    /** The whole cloud as one principal frame cut into slabs (fix tight boxes). */
    private static float[] fitCloud(float[] xyz, int count, int perPoly, int segments) {
        if (count <= 0) return null;
        double[] mean = new double[3];
        for (int i = 0; i < count; i++) {
            for (int a = 0; a < 3; a++) mean[a] += xyz[3 * i + a];
        }
        for (int a = 0; a < 3; a++) mean[a] /= count;
        double[][] cov = new double[3][3];
        for (int i = 0; i < count; i++) {
            double dx = xyz[3 * i] - mean[0], dy = xyz[3 * i + 1] - mean[1], dz = xyz[3 * i + 2] - mean[2];
            double[] d = {dx, dy, dz};
            for (int a = 0; a < 3; a++) {
                for (int b = 0; b < 3; b++) cov[a][b] += d[a] * d[b];
            }
        }
        double[][] axes = eigenAxes(cov);
        // vertices in the principal frame
        double[] p = new double[3 * count];
        for (int i = 0; i < count; i++) {
            double dx = xyz[3 * i] - mean[0], dy = xyz[3 * i + 1] - mean[1], dz = xyz[3 * i + 2] - mean[2];
            for (int k = 0; k < 3; k++) p[3 * i + k] = dx * axes[k][0] + dy * axes[k][1] + dz * axes[k][2];
        }
        double lo = Double.POSITIVE_INFINITY, hi = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < count; i++) {
            lo = Math.min(lo, p[3 * i]);
            hi = Math.max(hi, p[3 * i]);
        }
        if (!(hi - lo > 1.0E-6)) segments = 1;
        float[] out = new float[RigObb.SIZE * segments];
        int k = 0;
        double[] box = new double[6];
        for (int s = 0; s < segments; s++) {
            double a = segments == 1 ? Double.NEGATIVE_INFINITY : lo + (hi - lo) * s / segments;
            double b = segments == 1 || s == segments - 1 ? Double.POSITIVE_INFINITY : lo + (hi - lo) * (s + 1) / segments;
            if (s == 0) a = Double.NEGATIVE_INFINITY;
            if (slab(p, count, perPoly, a, b, box)) write(box, mean, axes, out, k++);
        }
        if (k == 0) return null;
        return k == segments ? out : java.util.Arrays.copyOf(out, RigObb.SIZE * k);
    }

    /** Bounds (frame coordinates) of the geometry inside the slab a <= t <= b; false when none. */
    private static boolean slab(double[] p, int count, int perPoly, double a, double b, double[] box) {
        for (int i = 0; i < 3; i++) {
            box[i] = Double.POSITIVE_INFINITY;
            box[i + 3] = Double.NEGATIVE_INFINITY;
        }
        boolean any = false;
        for (int start = 0; start < count; start += perPoly) {
            int n = Math.min(perPoly, count - start);
            for (int j = 0; j < n; j++) {
                int v = start + j;
                double t = p[3 * v];
                if (t >= a && t <= b) {
                    grow(box, p[3 * v], p[3 * v + 1], p[3 * v + 2]);
                    any = true;
                }
                // edges: a closed loop for polygons, one edge for a pair, none for a point
                if (n < 2 || (n == 2 && j == 1)) continue;
                int w = start + (j + 1) % n;
                any |= cross(p, v, w, a, box);
                any |= cross(p, v, w, b, box);
            }
        }
        return any;
    }

    private static boolean cross(double[] p, int v, int w, double c, double[] box) {
        if (Double.isInfinite(c)) return false;
        double tv = p[3 * v] - c, tw = p[3 * w] - c;
        if (!(tv * tw < 0)) return false;
        double f = tv / (tv - tw);
        grow(box, c, p[3 * v + 1] + f * (p[3 * w + 1] - p[3 * v + 1]), p[3 * v + 2] + f * (p[3 * w + 2] - p[3 * v + 2]));
        return true;
    }

    private static void grow(double[] b, double x, double y, double z) {
        b[0] = Math.min(b[0], x);
        b[1] = Math.min(b[1], y);
        b[2] = Math.min(b[2], z);
        b[3] = Math.max(b[3], x);
        b[4] = Math.max(b[4], y);
        b[5] = Math.max(b[5], z);
    }

    private static void write(double[] box, double[] mean, double[][] axes, float[] out, int k) {
        int o = RigObb.SIZE * k;
        double[] c = new double[3];
        for (int i = 0; i < 3; i++) c[i] = (box[i] + box[i + 3]) * 0.5;
        for (int a = 0; a < 3; a++) {
            out[o + a] = (float) (mean[a] + c[0] * axes[0][a] + c[1] * axes[1][a] + c[2] * axes[2][a]);
        }
        for (int e = 0; e < 3; e++) {
            float half = (float) Math.max((box[e + 3] - box[e]) * 0.5, MIN_HALF);
            for (int a = 0; a < 3; a++) out[o + 3 + 3 * e + a] = (float) axes[e][a] * half;
        }
    }

    /**
     * The eigenvectors of the symmetric {@code m} (destroyed) as rows, sorted by eigenvalue, largest first; an
     * orthonormal right-handed basis.
     */
    static double[][] eigenAxes(double[][] m) {
        double[][] v = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        for (int sweep = 0; sweep < SWEEPS; sweep++) {
            double off = m[0][1] * m[0][1] + m[0][2] * m[0][2] + m[1][2] * m[1][2];
            double diag = m[0][0] * m[0][0] + m[1][1] * m[1][1] + m[2][2] * m[2][2];
            if (off <= 1.0E-24 * Math.max(diag, 1.0E-300)) break;
            for (int pI = 0; pI < 2; pI++) {
                for (int q = pI + 1; q < 3; q++) {
                    if (Math.abs(m[pI][q]) < 1.0E-300) continue;
                    double theta = (m[q][q] - m[pI][pI]) / (2 * m[pI][q]);
                    double t = Math.signum(theta) / (Math.abs(theta) + Math.sqrt(theta * theta + 1));
                    if (theta == 0) t = 1;
                    double c = 1 / Math.sqrt(t * t + 1), s = t * c;
                    // m = J^T m J on rows/columns p, q
                    for (int r = 0; r < 3; r++) {
                        double mrp = m[r][pI], mrq = m[r][q];
                        m[r][pI] = c * mrp - s * mrq;
                        m[r][q] = s * mrp + c * mrq;
                    }
                    for (int r = 0; r < 3; r++) {
                        double mpr = m[pI][r], mqr = m[q][r];
                        m[pI][r] = c * mpr - s * mqr;
                        m[q][r] = s * mpr + c * mqr;
                    }
                    for (int r = 0; r < 3; r++) {
                        double vrp = v[r][pI], vrq = v[r][q];
                        v[r][pI] = c * vrp - s * vrq;
                        v[r][q] = s * vrp + c * vrq;
                    }
                }
            }
        }
        Integer[] order = {0, 1, 2};
        java.util.Arrays.sort(order, (x, y) -> Double.compare(m[y][y], m[x][x]));
        double[][] axes = new double[3][3];
        for (int k = 0; k < 3; k++) {
            for (int a = 0; a < 3; a++) axes[k][a] = v[a][order[k]];
        }
        // right-handed: third = first x second
        axes[2][0] = axes[0][1] * axes[1][2] - axes[0][2] * axes[1][1];
        axes[2][1] = axes[0][2] * axes[1][0] - axes[0][0] * axes[1][2];
        axes[2][2] = axes[0][0] * axes[1][1] - axes[0][1] * axes[1][0];
        return axes;
    }
}
