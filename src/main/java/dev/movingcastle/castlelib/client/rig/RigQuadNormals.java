/*
 * Adapted from Bendable Cuboids (MIT, Copyright (c) 2022 KosmX); changed by k1ngofpentacles: Quad.getDirection's
 * normal from the cross product of the two diagonals, kept; plain float arrays over a RigMesh's indexed quads, no
 * allocation, a zero-length result falls back to the previous normal instead of Direction.NORTH.
 * Licence: licenses/bendable-cuboids.txt.
 */
package dev.movingcastle.castlelib.client.rig;

/**
 * Rig P1: one normal per quad from its moved positions. Pure (no Minecraft classes), so the headless tests reach it.
 */
public final class RigQuadNormals {
    private RigQuadNormals() {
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
