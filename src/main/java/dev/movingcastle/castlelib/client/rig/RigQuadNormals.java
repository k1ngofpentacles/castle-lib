/*
 * Adapted from Bendable Cuboids (MIT, Copyright (c) 2022 KosmX); changed by k1ngofpentacles: Quad.getDirection's
 * normal from the cross product of the two diagonals, kept; plain float arrays over a RigMesh's indexed quads, no
 * allocation, a zero-length result falls back to the previous normal instead of Direction.NORTH.
 * Licence: licenses/bendable-cuboids.txt.
 */
package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.math.RigMesh;

/**
 * Rig P1: one normal per quad from its moved positions. Pure (no Minecraft classes), so the headless tests reach it.
 */
public final class RigQuadNormals {
    private RigQuadNormals() {
    }

    /** Quads with a diagonal-cross normal shorter than this (px squared, twice the area) are not drawn. */
    public static final float MIN_AREA2 = 1.0E-5F;

    /** Floats per quad in the {@link #computeZoned} output: 3 flat + 4 vertices x 3. */
    public static final int ZONED_STRIDE = 15;

    /**
     * Zoned meshes (spec 2 steps 6 and 7). Per quad {@code out} holds, at {@code q * 3}, the flat unit normal, then at
     * {@code quadCount * 3 + q * 12} the four vertex normals: a zone side face's vertex on a ring inside a zone takes the
     * average of its quad's normal and the neighbouring quad's of the same face (smooth along the limb, hard at the limb's
     * edges); every other vertex has its quad's normal. A quad is not drawn (flat normal all zero, see {@link #drawn})
     * when its area is zero (the collapsed inside quads of a crease), or when it is a zone side quad whose normal has
     * turned against the side of the limb it faces in the straight mesh (past the crease limit, spec 2 step 7).
     */
    public static void computeZoned(float[] pos, RigMesh mesh, float[] out) {
        computeZoned(pos, mesh, out, false);
    }

    /** Ring corners a rectangle to within this fraction of its size count as one rigid (twist-only) ring. */
    private static final float RIGID_TOL = 1.0E-3F;

    /**
     * As {@link #computeZoned(float[], RigMesh, float[])}. With {@code twisted} (some hinge of the part carries a twist) a
     * smooth ring whose four corners are still a rigid rectangle takes, for each side face, that ring's own frame axis
     * (the face's rest normal turned about the limb by exactly the ring's twist) instead of the average of the two
     * neighbouring quad normals: a twisted side quad is a ruled surface, and averaging quads of unequal length (the span's
     * ends) put up to 5 degrees of the wrong turn on the ring, a bright strip. Bent (mitre, fan) rings are not rectangles
     * and keep the average. {@code twisted} false is the old rule exactly.
     */
    public static void computeZoned(float[] pos, RigMesh mesh, float[] out, boolean twisted) {
        int[] quads = mesh.quads;
        int n = mesh.quadCount();
        float[] sign = mesh.zoneSign;
        for (int q = 0; q < n; q++) {
            int a = quads[q * 4] * 3, b = quads[q * 4 + 1] * 3, c = quads[q * 4 + 2] * 3, d = quads[q * 4 + 3] * 3;
            float ax = pos[a] - pos[c], ay = pos[a + 1] - pos[c + 1], az = pos[a + 2] - pos[c + 2];
            float bx = pos[b] - pos[d], by = pos[b + 1] - pos[d + 1], bz = pos[b + 2] - pos[d + 2];
            float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
            float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (!(len > MIN_AREA2) || !Float.isFinite(len)) {
                out[q * 3] = 0F;
                out[q * 3 + 1] = 0F;
                out[q * 3 + 2] = 0F;
                continue;
            }
            nx /= len;
            ny /= len;
            nz /= len;
            if (sign[q] != 0F) { // a zone side quad: turned against its straight side = inside out
                int ra = Math.min(Math.min(quads[q * 4], quads[q * 4 + 1]), Math.min(quads[q * 4 + 2], quads[q * 4 + 3])) >> 2;
                float mx = 0F, my = 0F, mz = 0F, qx = 0F, qy = 0F, qz = 0F;
                for (int k = 0; k < 8; k++) {
                    int p = (ra * 4 + k) * 3;
                    mx += pos[p];
                    my += pos[p + 1];
                    mz += pos[p + 2];
                }
                for (int k = 0; k < 4; k++) {
                    int p = quads[q * 4 + k] * 3;
                    qx += pos[p];
                    qy += pos[p + 1];
                    qz += pos[p + 2];
                }
                float ox = qx * 0.25F - mx * 0.125F, oy = qy * 0.25F - my * 0.125F, oz = qz * 0.25F - mz * 0.125F;
                if (sign[q] * (nx * ox + ny * oy + nz * oz) <= 0F) {
                    out[q * 3] = 0F;
                    out[q * 3 + 1] = 0F;
                    out[q * 3 + 2] = 0F;
                    continue;
                }
            }
            out[q * 3] = nx;
            out[q * 3 + 1] = ny;
            out[q * 3 + 2] = nz;
        }
        int base = n * 3;
        float[] frames = null; // per ring: [state 0 unknown / 1 rigid / -1 not, x axis xyz, z axis xyz], filled on first use
        if (twisted) {
            frames = FRAMES.get();
            int need = mesh.positionCount() / 4 * 7;
            if (frames.length < need) FRAMES.set(frames = new float[need]);
            java.util.Arrays.fill(frames, 0, need, 0F);
        }
        for (int q = 0; q < n; q++) {
            if (!drawn(out, q)) continue;
            int ra = Math.min(Math.min(quads[q * 4], quads[q * 4 + 1]), Math.min(quads[q * 4 + 2], quads[q * 4 + 3])) >> 2;
            for (int i = 0; i < 4; i++) {
                float nx = out[q * 3], ny = out[q * 3 + 1], nz = out[q * 3 + 2];
                int nb = (quads[q * 4 + i] >> 2) == ra ? mesh.below[q] : mesh.above[q];
                if (nb >= 0 && drawn(out, nb)) {
                    float sx = nx + out[nb * 3], sy = ny + out[nb * 3 + 1], sz = nz + out[nb * 3 + 2];
                    float len = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
                    if (len > 1.0E-6F) {
                        nx = sx / len;
                        ny = sy / len;
                        nz = sz / len;
                    }
                    if (twisted) { // a twisted limb: a rigid ring's face normal is the ring frame's own axis (see class note)
                        int ring = quads[q * 4 + i] >> 2;
                        if (frames[ring * 7] == 0F) rigidFrame(pos, ring, frames);
                        if (frames[ring * 7] > 0F) {
                            int f = ring * 7;
                            float xx = frames[f + 1], xy = frames[f + 2], xz = frames[f + 3];
                            float zx = frames[f + 4], zy = frames[f + 5], zz = frames[f + 6];
                            float dxn = xx * nx + xy * ny + xz * nz, dzn = zx * nx + zy * ny + zz * nz;
                            float ex, ey, ez, d;
                            if (Math.abs(dxn) >= Math.abs(dzn)) {
                                float sg = dxn < 0F ? -1F : 1F;
                                ex = xx * sg; ey = xy * sg; ez = xz * sg; d = Math.abs(dxn);
                            } else {
                                float sg = dzn < 0F ? -1F : 1F;
                                ex = zx * sg; ey = zy * sg; ez = zz * sg; d = Math.abs(dzn);
                            }
                            if (d > 0.7F) { // within about 45 degrees: the face this vertex belongs to
                                nx = ex;
                                ny = ey;
                                nz = ez;
                            }
                        }
                    }
                }
                out[base + q * 12 + i * 3] = nx;
                out[base + q * 12 + i * 3 + 1] = ny;
                out[base + q * 12 + i * 3 + 2] = nz;
            }
        }
    }

    private static final ThreadLocal<float[]> FRAMES = ThreadLocal.withInitial(() -> new float[16 * 7]);

    /** Fills ring {@code ring}'s slot in {@code f}: state 1 and the unit edge axes when its four corners are a rigid rectangle, else -1. */
    private static void rigidFrame(float[] pos, int ring, float[] f) {
        int r4 = ring * 4 * 3, o = ring * 7;
        float xx = pos[r4 + 3] - pos[r4], xy = pos[r4 + 4] - pos[r4 + 1], xz = pos[r4 + 5] - pos[r4 + 2];
        float zx = pos[r4 + 9] - pos[r4], zy = pos[r4 + 10] - pos[r4 + 1], zz = pos[r4 + 11] - pos[r4 + 2];
        float xl = (float) Math.sqrt(xx * xx + xy * xy + xz * xz), zl = (float) Math.sqrt(zx * zx + zy * zy + zz * zz);
        float dx = pos[r4 + 6] - (pos[r4 + 3] + zx), dy = pos[r4 + 7] - (pos[r4 + 4] + zy), dz = pos[r4 + 8] - (pos[r4 + 5] + zz);
        float tol = RIGID_TOL * Math.max(xl, zl);
        if (xl > 1.0E-3F && zl > 1.0E-3F && Math.abs(xx * zx + xy * zy + xz * zz) <= tol * Math.min(xl, zl)
                && Math.abs(dx) + Math.abs(dy) + Math.abs(dz) <= tol) {
            f[o] = 1F;
            f[o + 1] = xx / xl;
            f[o + 2] = xy / xl;
            f[o + 3] = xz / xl;
            f[o + 4] = zx / zl;
            f[o + 5] = zy / zl;
            f[o + 6] = zz / zl;
        } else {
            f[o] = -1F;
        }
    }

    /** True when quad {@code q} of a {@link #computeZoned} result is drawn. */
    public static boolean drawn(float[] out, int q) {
        return out[q * 3] != 0F || out[q * 3 + 1] != 0F || out[q * 3 + 2] != 0F;
    }

    /**
     * For each of {@code quadCount} quads (four indices into {@code pos}, xyz per position) writes the unit normal
     * (v0 - v2) x (v1 - v3) into {@code out} (3 per quad). A degenerate quad keeps what {@code out} held.
     */
    public static void compute(float[] pos, int[] quads, int quadCount, float[] out) {
        for (int q = 0; q < quadCount; q++) {
            int a = quads[q * 4] * 3, b = quads[q * 4 + 1] * 3, c = quads[q * 4 + 2] * 3, d = quads[q * 4 + 3] * 3;
            float ax = pos[a] - pos[c], ay = pos[a + 1] - pos[c + 1], az = pos[a + 2] - pos[c + 2];
            float bx = pos[b] - pos[d], by = pos[b + 1] - pos[d + 1], bz = pos[b + 2] - pos[d + 2];
            float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
            float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (!(len > 1.0E-12F) || !Float.isFinite(len)) continue;
            out[q * 3] = nx / len;
            out[q * 3 + 1] = ny / len;
            out[q * 3 + 2] = nz / len;
        }
    }
}
