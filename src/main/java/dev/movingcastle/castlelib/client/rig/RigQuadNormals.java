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
                }
                out[base + q * 12 + i * 3] = nx;
                out[base + q * 12 + i * 3 + 1] = ny;
                out[base + q * 12 + i * 3 + 2] = nz;
            }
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
