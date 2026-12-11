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
    /**
     * Half the gap (px) between the two rings a seam hinge cuts its part with: the near piece ends at {@code hinge -
     * SEAM_GAP}, the far piece starts at {@code hinge + SEAM_GAP} (toward the far end). It is above
     * {@link RigMath#PLANE_EPSILON}, so {@link RigMath#deform} puts each ring wholly on its own side of the hinge plane.
     */
    public static final float SEAM_GAP = 0.001F;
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

    /** The zone layout this mesh was built with, or null (today's one ring per hinge). Read by {@link RigMath#deform}. */
    public final Zones zones;
    /** Zoned meshes only (else null): per quad the quad of the same face just below / above it along the limb when the
     *  ring between them lies in a zone (smooth normals, spec 2 step 6), else -1. */
    public final int[] below, above;
    /** Zoned meshes only: per quad +1 / -1 = the winding sign of a zone side quad of the straight mesh (the side its
     *  normal must keep, spec 2 step 7), 0 = not a zone quad. */
    public final float[] zoneSign;

    private RigMesh(float[] positions, int[] quads, float[] uvs, int[] faces, Zones zones, int[] below, int[] above,
                    float[] zoneSign) {
        this.positions = positions;
        this.quads = quads;
        this.uvs = uvs;
        this.faces = faces;
        this.zones = zones;
        this.below = below;
        this.above = above;
        this.zoneSign = zoneSign;
    }

    /** True when this mesh has bend zones (normals per vertex, quads that can be skipped). */
    public boolean zoned() {
        return zones != null;
    }

    /**
     * The bend zones of a chain, one optional record per hinge (spec section 2): {@code rootPx} and {@code farPx} the
     * zone's length each side of the hinge plane, {@code steps} 1..{@link #MAX_STEPS} (m, so m + 1 rings), optional
     * {@code weights} (m values; the share of ring j is their running sum over their total, default j / m) and the side
     * swell {@code bulge}. Plain arrays, built once at bake.
     */
    public static final class Zones {
        public static final int MAX_STEPS = 6;
        /** The lint's rule (spec section 4): no step between neighbouring rings above this many degrees of twist. */
        public static final float MAX_TWIST_STEP_DEG = 28F; // PROVISIONAL(smooth-joints)
        final float[] rootPx, farPx, bulge;
        final int[] steps;
        final float[][] shares; // per hinge: m + 1 shares, share[0] = 0 and share[m] = 1 exactly
        /** Twist span per hinge, px past the hinge plane (negative on the root side); {@code twTo > twFrom} = a span. */
        final float[] twFrom, twTo, twMaxDeg;
        final float[][] twExtra; // extra ring places, px past the hinge plane

        public Zones(int hingeCount) {
            rootPx = new float[hingeCount];
            farPx = new float[hingeCount];
            bulge = new float[hingeCount];
            steps = new int[hingeCount];
            shares = new float[hingeCount][];
            twFrom = new float[hingeCount];
            twTo = new float[hingeCount];
            twMaxDeg = new float[hingeCount];
            twExtra = new float[hingeCount][];
        }

        /**
         * Spreads hinge {@code i}'s twist over a span (spec section 4) instead of the hinge plane: a ring {@code past}
         * px beyond the plane carries {@code w * twist}, {@code w} rising linearly 0 to 1 from {@code fromPast} to
         * {@code toPast}. {@code extraPast} (may be null) adds rings at those places outside the zone; {@code
         * maxTwistDeg} (the largest twist the hinge can take) lets the mesh add a ring wherever a step between
         * neighbouring rings would exceed {@link #MAX_TWIST_STEP_DEG}. The hinge needs a zone first. Returns this.
         */
        public Zones setTwist(int i, float fromPast, float toPast, float[] extraPast, float maxTwistDeg) {
            if (steps[i] < 1) throw new IllegalStateException("a twist span needs the hinge's zone");
            if (!(toPast > fromPast)) throw new IllegalArgumentException("twist span");
            twFrom[i] = fromPast;
            twTo[i] = toPast;
            twMaxDeg[i] = Math.abs(maxTwistDeg);
            twExtra[i] = extraPast == null ? new float[0] : extraPast.clone();
            return this;
        }

        public boolean hasTwist(int i) {
            return twTo[i] > twFrom[i];
        }

        /** The share of hinge {@code i}'s twist a ring {@code past} px beyond its plane carries. */
        public float twistWeight(int i, float past) {
            float w = (past - twFrom[i]) / (twTo[i] - twFrom[i]);
            return w < 0F ? 0F : (w > 1F ? 1F : w);
        }

        /** Sets hinge {@code i}'s zone; {@code weights} may be null. Returns this. */
        public Zones set(int i, float rootPx, float farPx, int steps, float[] weights, float bulge) {
            if (steps < 1 || steps > MAX_STEPS) throw new IllegalArgumentException("steps " + steps);
            if (!(rootPx >= 0F && farPx >= 0F && rootPx + farPx > 0F)) throw new IllegalArgumentException("zone_px");
            float[] sh = new float[steps + 1];
            if (weights != null && weights.length > 0) {
                if (weights.length != steps) throw new IllegalArgumentException("weights need " + steps + " values");
                float tot = 0F;
                for (float w : weights) {
                    if (!(w > 0F)) throw new IllegalArgumentException("weights must be positive");
                    tot += w;
                }
                float acc = 0F;
                for (int j = 0; j < steps; j++) {
                    acc += weights[j];
                    sh[j + 1] = acc / tot;
                }
            } else {
                for (int j = 0; j <= steps; j++) sh[j] = (float) j / steps;
            }
            sh[steps] = 1F;
            this.rootPx[i] = rootPx;
            this.farPx[i] = farPx;
            this.steps[i] = steps;
            this.shares[i] = sh;
            this.bulge[i] = bulge;
            return this;
        }

        public int hingeCount() {
            return steps.length;
        }

        public boolean has(int i) {
            return steps[i] > 0;
        }

        public boolean any() {
            for (int s : steps) if (s > 0) return true;
            return false;
        }

        /** Distance (px) of ring {@code j} past the hinge plane toward the far end (negative on the root side). */
        public float ringPast(int i, int j) {
            return -rootPx[i] + j * (rootPx[i] + farPx[i]) / steps[i];
        }
    }

    /** True when two meshes have the same layout (used by tests of the mesh levels). */
    public int ringCount() {
        return positions.length / 12;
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
        return build(chain, texU, texV, growX, growY, growZ, mirror, texWidth, texHeight, faceMask, null);
    }

    /**
     * As above with bend zones (spec section 2): a hinge with a zone gets {@code steps + 1} rings over the zone instead
     * of one ring at its plane; rings that land on the same height merge. {@code zones} null (or none set) = today's
     * layout exactly.
     */
    public static RigMesh build(RigChain chain, float texU, float texV, float growX, float growY, float growZ,
                                boolean mirror, float texWidth, float texHeight, int faceMask, Zones zones) {
        return build(chain, texU, texV, growX, growY, growZ, mirror, texWidth, texHeight, faceMask, zones, null, false);
    }

    /**
     * Smooth joints part 5 (mesh levels): as above, plus {@code staticRings} (part-space y, px: the seat zone's rings,
     * undeformed by the hinges, merged with any ring at the same height, outside the cube ignored) and
     * {@code noHingeRings} (no ring at a hinge plane or in a zone: the seat mesh, spec section 7 rule 4; a seam hinge
     * still cuts every level, the seat mesh too, into its two rigid pieces: 0.8.11, the wrist).
     */
    public static RigMesh build(RigChain chain, float texU, float texV, float growX, float growY, float growZ,
                                boolean mirror, float texWidth, float texHeight, int faceMask, Zones zones,
                                float[] staticRings, boolean noHingeRings) {
        if (noHingeRings) zones = null;
        if (zones != null && !zones.any()) zones = null;
        if (zones != null && zones.hingeCount() != chain.hingeCount())
            throw new IllegalArgumentException("zones for " + zones.hingeCount() + " hinges, chain has " + chain.hingeCount());
        float dimX = chain.maxX - chain.minX, dimY = chain.maxY - chain.minY, dimZ = chain.maxZ - chain.minZ;
        float x0 = chain.minX - growX, x1 = chain.maxX + growX;
        if (mirror) {
            float t = x0;
            x0 = x1;
            x1 = t;
        }
        float z0 = chain.minZ - growZ, z1 = chain.maxZ + growZ;
        int n = chain.hingeCount();
        int cap = 2 + n * (zones == null ? 2 : ENTRIES) + (staticRings == null ? 0 : staticRings.length);
        float[] ys = new float[cap];
        float[] vs = new float[cap]; // texture v offset of each ring along the side faces
        boolean[] ringSmooth = new boolean[cap]; // the ring belongs to a zone
        boolean[] gapBelow = new boolean[cap];   // the strip between this ring and the one below lies inside a zone
        boolean[] seamGap = new boolean[cap];    // the ring below is the other side of a seam: no strip between them
        int rings = 0;
        ys[rings] = chain.minY - growY;
        vs[rings++] = 0F;
        float dir = chain.farIsMaxY ? 1F : -1F;
        for (int kk = 0; kk < n; kk++) {
            int i = chain.farIsMaxY ? kk : n - 1 - kk; // increasing y
            float h = chain.hingeY(i);
            if (chain.bound(i)) continue; // hand-grip-axis: no plane of its own, the hinge before it cuts the ring
            if (chain.cut(i)) { // a seam cuts the cube in two closed boxes, even the seat mesh (no zone on a seam)
                if (Math.abs(h - SEAM_GAP - ys[rings - 1]) < 1.0E-4F) { // the hinge before it ends its twist span here: one ring
                    ringSmooth[rings - 1] = true;
                } else {
                    ys[rings] = h - SEAM_GAP;
                    vs[rings++] = h - SEAM_GAP - chain.minY;
                }
                ys[rings] = h + SEAM_GAP;
                vs[rings] = h + SEAM_GAP - chain.minY;
                seamGap[rings++] = true;
                continue;
            }
            if (noHingeRings) continue;
            if (zones == null || !zones.has(i)) {
                ys[rings] = h;
                vs[rings++] = h - chain.minY;
                continue;
            }
            int m = zones.steps[i];
            // this hinge's rings by distance past its plane (ascending): the zone's, then twist rings
            float[] entP = new float[ENTRIES];
            int[] entZ = new int[ENTRIES]; // zone ring index, or -1 for a twist ring
            int ne = 0;
            for (int zj = 0; zj <= m; zj++) {
                entP[ne] = zones.ringPast(i, zj);
                entZ[ne++] = zj;
            }
            if (zones.hasTwist(i)) ne = twistRings(zones, i, chain, h, dir, entP, entZ, ne);
            for (int e = 0; e < ne; e++) {
                int idx = chain.farIsMaxY ? e : ne - 1 - e;
                float y = h + dir * entP[idx];
                boolean zoneRing = entZ[idx] >= 0;
                if (y < chain.minY - 1.0E-4F || y > chain.maxY + 1.0E-4F) {
                    if (zoneRing) throw new IllegalArgumentException("zone of hinge " + i + " leaves the cube");
                    continue;
                }
                if (Math.abs(y - ys[rings - 1]) < 1.0E-4F) {
                    if (zoneRing || zones.hasTwist(i)) ringSmooth[rings - 1] = true;
                    continue;
                }
                ys[rings] = y;
                vs[rings] = y - chain.minY;
                ringSmooth[rings] = true;
                gapBelow[rings] = zoneRing && (chain.farIsMaxY ? entZ[idx] > 0 : entZ[idx] < m);
                rings++;
            }
        }
        if (zones != null && Math.abs(chain.maxY + growY - ys[rings - 1]) < 1.0E-4F) {
            ringSmooth[rings - 1] = true; // a zone ending on the far cap: that ring is the cap ring
            vs[rings - 1] = dimY;
        } else {
            ys[rings] = chain.maxY + growY;
            vs[rings++] = dimY;
        }
        if (staticRings != null) { // the seat zone's rings, sorted into place; a ring within 1e-4 of another merges
            float[] sorted = staticRings.clone();
            java.util.Arrays.sort(sorted);
            for (float y : sorted) {
                if (y <= ys[0] + 1.0E-4F || y >= ys[rings - 1] - 1.0E-4F) continue;
                int at = 1;
                while (at < rings - 1 && ys[at] < y - 1.0E-4F) at++;
                if (Math.abs(ys[at] - y) <= 1.0E-4F || seamGap[at]) continue; // not inside a seam's gap
                System.arraycopy(seamGap, at, seamGap, at + 1, rings - at);
                seamGap[at] = false;
                System.arraycopy(ys, at, ys, at + 1, rings - at);
                System.arraycopy(vs, at, vs, at + 1, rings - at);
                System.arraycopy(ringSmooth, at, ringSmooth, at + 1, rings - at);
                System.arraycopy(gapBelow, at, gapBelow, at + 1, rings - at);
                ys[at] = y;
                vs[at] = y - chain.minY;
                ringSmooth[at] = true;
                gapBelow[at] = false;
                rings++;
            }
        }
        float[] cx = {x0, x1, x1, x0};
        float[] cz = {z0, z0, z1, z1};
        float[] pos = new float[rings * 4 * 3];
        // 0.8.11 (lq-310): the limb narrowing. A ring at rest height y is inset on each side by the BASE cube's half extent
        // x (1 - f(y)), x and z apart, the same absolute px whatever the grow (overlay and armour layers keep their offsets)
        RigTaper taper = chain.taper();
        float halfX = (chain.maxX - chain.minX) * 0.5F, halfZ = (chain.maxZ - chain.minZ) * 0.5F;
        for (int r = 0; r < rings; r++) {
            float ix = 0F, iz = 0F;
            if (taper != null) {
                float lost = 1F - taper.factor(ys[r]);
                ix = halfX * lost;
                iz = halfZ * lost;
            }
            for (int c = 0; c < 4; c++) {
                int p = (r * 4 + c) * 3;
                pos[p] = cx[c] + (cx[c] < chain.centreX ? ix : -ix);
                pos[p + 1] = ys[r];
                pos[p + 2] = cz[c] + (cz[c] < chain.centreZ ? iz : -iz);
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
        int seams = 0;
        for (int r2 = 1; r2 < rings; r2++) if (seamGap[r2]) seams++;
        if ((faceMask & UP) != 0) count += 2 * seams; // the two caps of each seam, the far-end face square
        for (int bit : new int[]{WEST, NORTH, EAST, SOUTH}) if ((faceMask & bit) != 0) count += rings - 1 - seams;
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
        int[] below = zones == null ? null : new int[count];
        int[] above = zones == null ? null : new int[count];
        float[] zoneSign = zones == null ? null : new float[count];
        if (zones != null) {
            java.util.Arrays.fill(below, -1);
            java.util.Arrays.fill(above, -1);
        }
        int[] prevOfFace = new int[6];
        java.util.Arrays.fill(prevOfFace, -1);
        for (int s = 0; s < last; s++) {
            if (seamGap[s + 1]) { // between the two pieces: only the caps, no strip across
                java.util.Arrays.fill(prevOfFace, -1);
                if ((faceMask & UP) != 0) {
                    // the lower piece's cap faces +y (as the UP quad does), the upper piece's faces -y; both show the
                    // far-end face square (the UP quad's), the second one mirrored by its reversed winding
                    put(quads, uvs, faces, at, UP, 1, 0, 3, 2, s, s, l, q, m, p, texWidth, texHeight, mirror);
                    put(quads, uvs, faces, at, UP, 2, 3, 0, 1, s + 1, s + 1, l, p, m, q, texWidth, texHeight, mirror);
                }
                continue;
            }
            int firstOfStrip = at[0];
            float va = q + vs[s], vb = q + vs[s + 1];
            if ((faceMask & WEST) != 0) // {v0, v4, v3}
                put(quads, uvs, faces, at, WEST, 0, 3, 3, 0, s, s + 1, j, va, k, vb, texWidth, texHeight, mirror);
            if ((faceMask & NORTH) != 0) // {v1, v0, v2}
                put(quads, uvs, faces, at, NORTH, 1, 0, 0, 1, s, s + 1, k, va, l, vb, texWidth, texHeight, mirror);
            if ((faceMask & EAST) != 0) // {v5, v1, v6}
                put(quads, uvs, faces, at, EAST, 2, 1, 1, 2, s, s + 1, l, va, nn, vb, texWidth, texHeight, mirror);
            if ((faceMask & SOUTH) != 0) // {v4, v5, v7}
                put(quads, uvs, faces, at, SOUTH, 3, 2, 2, 3, s, s + 1, nn, va, o, vb, texWidth, texHeight, mirror);
            if (zones != null) {
                for (int qi = firstOfStrip; qi < at[0]; qi++) {
                    int f = Integer.numberOfTrailingZeros(faces[qi]); // the face bit's index, 2..5 for side faces
                    int prev = prevOfFace[f];
                    if (ringSmooth[s] && prev >= 0) {
                        below[qi] = prev;
                        above[prev] = qi;
                    }
                    prevOfFace[f] = qi;
                    if (gapBelow[s + 1]) zoneSign[qi] = windingSign(pos, quads, qi, s, s + 1);
                }
            }
        }
        return new RigMesh(pos, quads, uvs, faces, zones, below, above, zoneSign);
    }

    /** Most rings one hinge's zone and twist span may cut. */
    private static final int ENTRIES = 48;

    /**
     * Adds hinge {@code i}'s twist rings to the sorted entries: the extra rings, the span's two ends (outside the zone
     * and the cube), then rings so no step between neighbours carries more than {@link Zones#MAX_TWIST_STEP_DEG} of
     * twist (a step between two zone rings is the zone's and is left). Returns the new count.
     */
    private static int twistRings(Zones zones, int i, RigChain chain, float h, float dir, float[] p, int[] z, int ne) {
        float lo = -zones.rootPx[i] - 1.0E-4F, hi = zones.farPx[i] + 1.0E-4F;
        float[] cand = new float[zones.twExtra[i].length + 2];
        System.arraycopy(zones.twExtra[i], 0, cand, 0, cand.length - 2);
        cand[cand.length - 2] = zones.twFrom[i];
        cand[cand.length - 1] = zones.twTo[i];
        for (float c : cand) {
            float y = h + dir * c;
            if (c >= lo && c <= hi) continue;
            if (y <= chain.minY + 1.0E-4F || y >= chain.maxY - 1.0E-4F) continue;
            int at = 0;
            boolean dup = false;
            while (at < ne && p[at] < c - 1.0E-4F) at++;
            if (at < ne && Math.abs(p[at] - c) <= 1.0E-4F) dup = true;
            if (dup) continue;
            if (ne >= ENTRIES) throw new IllegalArgumentException("too many twist rings on hinge " + i);
            System.arraycopy(p, at, p, at + 1, ne - at);
            System.arraycopy(z, at, z, at + 1, ne - at);
            p[at] = c;
            z[at] = -1;
            ne++;
        }
        float[] np = new float[ENTRIES];
        int[] nz = new int[ENTRIES];
        int k = 0;
        for (int e = 0; e < ne; e++) {
            if (e > 0 && !(z[e] >= 0 && z[e - 1] >= 0)) {
                float step = zones.twMaxDeg[i] * Math.abs(zones.twistWeight(i, p[e]) - zones.twistWeight(i, p[e - 1]));
                int extra = (int) Math.ceil(step / Zones.MAX_TWIST_STEP_DEG - 1.0E-4) - 1;
                for (int x = 1; x <= extra; x++) {
                    if (k >= ENTRIES - 1) throw new IllegalArgumentException("too many twist rings on hinge " + i);
                    np[k] = p[e - 1] + (p[e] - p[e - 1]) * x / (extra + 1);
                    nz[k++] = -1;
                }
            }
            if (k >= ENTRIES) throw new IllegalArgumentException("too many twist rings on hinge " + i);
            np[k] = p[e];
            nz[k++] = z[e];
        }
        System.arraycopy(np, 0, p, 0, k);
        System.arraycopy(nz, 0, z, 0, k);
        return k;
    }

    /**
     * +1 or -1: the side of the quad's own outward direction (quad centre minus the middle of its two rings) its
     * diagonal-cross normal (v0 - v2) x (v1 - v3) falls on in this (straight) mesh.
     */
    private static float windingSign(float[] pos, int[] quads, int qi, int ra, int rb) {
        float mx = 0F, my = 0F, mz = 0F;
        for (int r = ra; r <= rb; r++) {
            for (int c = 0; c < 4; c++) {
                mx += pos[(r * 4 + c) * 3];
                my += pos[(r * 4 + c) * 3 + 1];
                mz += pos[(r * 4 + c) * 3 + 2];
            }
        }
        mx /= 8F;
        my /= 8F;
        mz /= 8F;
        float cx = 0F, cy = 0F, cz = 0F;
        for (int i = 0; i < 4; i++) {
            int p = quads[qi * 4 + i] * 3;
            cx += pos[p];
            cy += pos[p + 1];
            cz += pos[p + 2];
        }
        cx = cx / 4F - mx;
        cy = cy / 4F - my;
        cz = cz / 4F - mz;
        int a = quads[qi * 4] * 3, b = quads[qi * 4 + 1] * 3, c = quads[qi * 4 + 2] * 3, d = quads[qi * 4 + 3] * 3;
        float ax = pos[a] - pos[c], ay = pos[a + 1] - pos[c + 1], az = pos[a + 2] - pos[c + 2];
        float bx = pos[b] - pos[d], by = pos[b + 1] - pos[d + 1], bz = pos[b + 2] - pos[d + 2];
        float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
        return nx * cx + ny * cy + nz * cz >= 0F ? 1F : -1F;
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
