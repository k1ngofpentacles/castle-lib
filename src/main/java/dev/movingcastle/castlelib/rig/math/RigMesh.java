/*
 * Adapted from Bendable Cuboids (MIT, Copyright (c) 2022 KosmX); changed by k1ngofpentacles: BendableCuboid's corner
 * table and face table (vanilla's cube layout) and Quad's vertex/UV order and mirror flip, kept; the side faces are cut
 * only at the chain's hinge planes (one strip per segment) instead of Quad.createAndAddQuads' one-pixel layers; shared
 * positions are indexed rings instead of a RememberingPos map; plain arrays, no Minecraft classes.
 * Licence: licenses/bendable-cuboids.txt.
 */
package dev.movingcastle.castlelib.rig.math;

/**
 * The quads of a hinged cube (rig T0, for P1's cube): built once per baked cube, then its {@link #positions} go through
 * {@link RigMath#deform} whenever the pose changes. Up and down faces are whole; each side face is cut into one strip
 * per segment at every hinge plane.
 *
 * <p>Positions are rings of four corners, one ring per y level in increasing y (min, hinge planes, max); index
 * {@code ring * 4 + corner}, corners (x0,z0), (x1,z0), (x1,z1), (x0,z1) where x0/x1 swap when mirrored (as Bendable
 * Cuboids and vanilla do). Each quad lists four position indices and four (u, v) pairs already divided by the texture
 * size, in vanilla's Polygon order: [origin, origin+U, origin+U+V, origin+V] with UVs (u2,v1), (u1,v1), (u1,v2),
 * (u2,v2), reversed when mirrored.
 */
public final class RigMesh {
    /** Face bits, in {@code Direction} ordinal order. */
    public static final int DOWN = 1, UP = 2, NORTH = 4, SOUTH = 8, WEST = 16, EAST = 32, ALL = 63;

    /** xyz per position, straight. */
    public final float[] positions;
    /** Four position indices per quad. */
    public final int[] quads;
    /** Eight floats per quad: (u, v) for each of its four vertices. */
    public final float[] uvs;
    /** The face bit each quad belongs to. */
    public final int[] faces;

    private RigMesh(float[] positions, int[] quads, float[] uvs, int[] faces) {
        this.positions = positions;
        this.quads = quads;
        this.uvs = uvs;
        this.faces = faces;
    }

    public int positionCount() {
        return positions.length / 3;
    }

    public int quadCount() {
        return faces.length;
    }

    /**
     * The split quads of {@code chain}'s cube with vanilla's box UV layout from (texU, texV), grown by {@code grow} on
     * every side (overlay and armour layers).
     */
    public static RigMesh build(RigChain chain, float texU, float texV, float growX, float growY, float growZ,
                                boolean mirror, float texWidth, float texHeight, int faceMask) {
        float dimX = chain.maxX - chain.minX, dimY = chain.maxY - chain.minY, dimZ = chain.maxZ - chain.minZ;
        float x0 = chain.minX - growX, x1 = chain.maxX + growX;
        if (mirror) {
            float t = x0;
            x0 = x1;
            x1 = t;
        }
        float z0 = chain.minZ - growZ, z1 = chain.maxZ + growZ;
        int n = chain.hingeCount();
        int rings = n + 2;
        float[] ys = new float[rings];
        float[] vs = new float[rings]; // texture v offset of each ring along the side faces
        ys[0] = chain.minY - growY;
        vs[0] = 0F;
        ys[rings - 1] = chain.maxY + growY;
        vs[rings - 1] = dimY;
        for (int i = 0; i < n; i++) {
            float h = chain.hingeY(i);
            int r = chain.farIsMaxY ? i + 1 : n - i;
            ys[r] = h;
            vs[r] = h - chain.minY;
        }
        float[] cx = {x0, x1, x1, x0};
        float[] cz = {z0, z0, z1, z1};
        float[] pos = new float[rings * 4 * 3];
        for (int r = 0; r < rings; r++) {
            for (int c = 0; c < 4; c++) {
                int p = (r * 4 + c) * 3;
                pos[p] = cx[c];
                pos[p + 1] = ys[r];
                pos[p + 2] = cz[c];
            }
        }
        // vanilla UV columns and rows (BendableCuboid j..r)
        float j = texU, k = texU + dimZ, l = texU + dimZ + dimX, m = texU + dimZ + dimX + dimX;
        float nn = texU + dimZ + dimX + dimZ, o = texU + dimZ + dimX + dimZ + dimX;
        float p = texV, q = texV + dimZ, r = texV + dimZ + dimY;
        int last = rings - 1;
        int count = 0;
        if ((faceMask & DOWN) != 0) count++;
        if ((faceMask & UP) != 0) count++;
        for (int bit : new int[]{WEST, NORTH, EAST, SOUTH}) if ((faceMask & bit) != 0) count += rings - 1;
        int[] quads = new int[count * 4];
        float[] uvs = new float[count * 8];
        int[] faces = new int[count];
        int[] at = {0};
        // corner ids: v0..v7 of Bendable Cuboids / vanilla as (ring 0 or last, corner)
        // v0 (x0,y0,z0)=c0  v1 (x1,y0,z0)=c1  v2 (x1,y1,z0)=c1  v3 (x0,y1,z0)=c0
        // v4 (x0,y0,z1)=c3  v5 (x1,y0,z1)=c2  v6 (x1,y1,z1)=c2  v7 (x0,y1,z1)=c3
        if ((faceMask & DOWN) != 0) // {v5, v4, v1}: origin v5, U to v4, V to v1
            put(quads, uvs, faces, at, DOWN, 2, 3, 0, 1, 0, 0, k, p, l, q, texWidth, texHeight, mirror);
        if ((faceMask & UP) != 0) // {v2, v3, v6}
            put(quads, uvs, faces, at, UP, 1, 0, 3, 2, last, last, l, q, m, p, texWidth, texHeight, mirror);
        for (int s = 0; s < last; s++) {
            float va = q + vs[s], vb = q + vs[s + 1];
            if ((faceMask & WEST) != 0) // {v0, v4, v3}
                put(quads, uvs, faces, at, WEST, 0, 3, 3, 0, s, s + 1, j, va, k, vb, texWidth, texHeight, mirror);
            if ((faceMask & NORTH) != 0) // {v1, v0, v2}
                put(quads, uvs, faces, at, NORTH, 1, 0, 0, 1, s, s + 1, k, va, l, vb, texWidth, texHeight, mirror);
            if ((faceMask & EAST) != 0) // {v5, v1, v6}
                put(quads, uvs, faces, at, EAST, 2, 1, 1, 2, s, s + 1, l, va, nn, vb, texWidth, texHeight, mirror);
            if ((faceMask & SOUTH) != 0) // {v4, v5, v7}
                put(quads, uvs, faces, at, SOUTH, 3, 2, 2, 3, s, s + 1, nn, va, o, vb, texWidth, texHeight, mirror);
        }
        return new RigMesh(pos, quads, uvs, faces);
    }

    /**
     * One quad: origin corner {@code co} and U corner {@code cu} on ring {@code ra}; V corner {@code cv} and U+V corner
     * {@code cuv} on ring {@code rb}. For side faces cv = co and cuv = cu (V runs along y); for the caps the rings match.
     */
    private static void put(int[] quads, float[] uvs, int[] faces, int[] at, int face, int co, int cu, int cuv, int cv,
                            int ra, int rb, float u1, float v1, float u2, float v2, float tw, float th, boolean mirror) {
        int qi = at[0]++;
        int[] idx = {ra * 4 + co, ra * 4 + cu, rb * 4 + cuv, rb * 4 + cv};
        float[] uv = {u2 / tw, v1 / th, u1 / tw, v1 / th, u1 / tw, v2 / th, u2 / tw, v2 / th};
        for (int i = 0; i < 4; i++) {
            int src = mirror ? 3 - i : i;
            quads[qi * 4 + i] = idx[src];
            uvs[qi * 8 + i * 2] = uv[src * 2];
            uvs[qi * 8 + i * 2 + 1] = uv[src * 2 + 1];
        }
        faces[qi] = face;
    }
}
