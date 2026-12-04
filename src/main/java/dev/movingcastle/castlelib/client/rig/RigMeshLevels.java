package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.math.RigChain;
import dev.movingcastle.castlelib.rig.math.RigMesh;

/**
 * Smooth joints part 5 (spec section 7 rule 4): the three meshes of one cube, built once at bake, and the pure rules
 * that choose between them. Pure (no Minecraft classes), so the headless tests reach it.
 * <ul>
 * <li>{@link #LEAN}: today's layout, one ring per hinge (also what a part without zone blocks gets, in all three slots).</li>
 * <li>{@link #SMOOTH}: every hinge's zone, its twist span, and the seat zone's rings.</li>
 * <li>{@link #SEAT}: only the seat zone's rings (arm 6, leg 5), no ring at any hinge; the body's is the straight cube.
 * Built now; chosen only once part 6 writes seat values ({@link #pick}'s {@code seatOnly}).</li>
 * </ul>
 * PROVISIONAL(smooth-joints): the 2-block hysteresis and 24-block range come from {@code zone_lod} in joints.json.
 */
public final class RigMeshLevels {
    /** No rig mesh: vanilla's own compile. */
    public static final int VANILLA = -1;
    public static final int SEAT = 0, SMOOTH = 1, LEAN = 2;

    /** PROVISIONAL(smooth-joints): how near a share-made twist span end must lie to the next zone's start to snap to it. */
    private static final float SPAN_SNAP_PX = 0.02F;

    public final RigMesh seat, smooth, lean;
    /** The zones the smooth mesh was cut with (null = none for this part). */
    public final RigMesh.Zones zones;

    /** The seat's {rootPx, farPx, twistFromPx, twistToPx} (part 6), or null when the part has no seat in the table. */
    private float[] seatGeom;

    /** True when this cube draws a seated root (a seat in the table; the seat mesh is then distinct from the lean one). */
    public boolean seatCapable() {
        return seatGeom != null;
    }

    public float[] seatGeom() {
        return seatGeom;
    }

    private RigMeshLevels(RigMesh seat, RigMesh smooth, RigMesh lean, RigMesh.Zones zones) {
        this.seat = seat;
        this.smooth = smooth;
        this.lean = lean;
        this.zones = zones;
    }

    /** Levels from one explicit zone layout (smooth = zoned, seat and lean = today's); no table involved. */
    public static RigMeshLevels explicit(RigChain chain, float texU, float texV, float growX, float growY, float growZ,
                                         boolean mirror, float texWidth, float texHeight, int faceMask, RigMesh.Zones zones) {
        RigMesh lean = RigMesh.build(chain, texU, texV, growX, growY, growZ, mirror, texWidth, texHeight, faceMask);
        if (zones == null || !zones.any()) return new RigMeshLevels(lean, lean, lean, null);
        RigMesh smooth = RigMesh.build(chain, texU, texV, growX, growY, growZ, mirror, texWidth, texHeight, faceMask, zones);
        return new RigMeshLevels(lean, smooth, lean, zones);
    }

    private float[] restNormals;

    /**
     * 0.8.11 (lq-310): the lean mesh's flat unit normals at rest (3 a quad), computed once from its own positions (which are
     * the rest positions) and kept. A resting narrowed limb draws the lean mesh with these: no deform, no cache slot.
     */
    public float[] restNormals() {
        float[] n = restNormals;
        if (n == null) {
            n = new float[lean.quadCount() * 3];
            RigQuadNormals.compute(lean.positions, lean.quads, lean.quadCount(), n);
            restNormals = n;
        }
        return n;
    }

    public RigMesh mesh(int level) {
        return level == SEAT ? seat : (level == SMOOTH ? smooth : lean);
    }

    /** The largest position array of the three (floats). */
    public int maxPositionFloats() {
        return Math.max(seat.positions.length, Math.max(smooth.positions.length, lean.positions.length));
    }

    /** The largest per-mesh normal array (floats): 15 a quad when zoned, else 3. */
    public int maxNormalFloats() {
        return Math.max(normalFloats(seat), Math.max(normalFloats(smooth), normalFloats(lean)));
    }

    public static int normalFloats(RigMesh m) {
        return m.zoned() ? m.quadCount() * RigQuadNormals.ZONED_STRIDE : m.quadCount() * 3;
    }

    /**
     * Builds the three meshes of {@code chain} (a cube of base or overlay {@code part}) from {@code joints}. A part with
     * no zone and no seat in the table gets the lean mesh in all three slots (today's behaviour exactly). A zone that
     * leaves the cube throws IllegalArgumentException, as {@link RigMesh#build} does.
     */
    public static RigMeshLevels build(RigJoints joints, String part, RigChain chain, int texU, int texV, float growX,
                                      float growY, float growZ, boolean mirror, float texWidth, float texHeight, int faceMask) {
        RigMesh.Zones zones = joints == null ? null : zonesFor(joints, part, chain);
        float[] seatRings = joints == null ? null : seatRingsFor(joints, part);
        RigMesh lean = RigMesh.build(chain, texU, texV, growX, growY, growZ, mirror, texWidth, texHeight, faceMask);
        if (zones == null && seatRings == null) return new RigMeshLevels(lean, lean, lean, null);
        RigMesh smooth = RigMesh.build(chain, texU, texV, growX, growY, growZ, mirror, texWidth, texHeight, faceMask, zones,
                seatRings, false);
        RigMesh seat = RigMesh.build(chain, texU, texV, growX, growY, growZ, mirror, texWidth, texHeight, faceMask, null,
                seatRings, true);
        RigMeshLevels out = new RigMeshLevels(seat, smooth, lean, zones);
        String seatId = seatOf(RigChains.basePart(joints, part));
        RigJoints.Seat sc = seatId == null ? null : joints.seats().get(seatId);
        if (sc != null && seatRings != null) out.seatGeom = new float[] {sc.rootPx(), sc.farPx(), sc.twistFromPx(), sc.twistToPx()};
        return out;
    }

    // ------------------------------------------------------------------------------------------------ the choice

    /**
     * Hysteresis (spec section 7 rule 4): a smooth cube turns lean once it is beyond {@code within + hysteresis / 2}
     * blocks, a lean one turns smooth again within {@code within - hysteresis / 2}; between them the state holds.
     */
    public static boolean far(float distBlocks, float within, float hysteresis, boolean wasFar) {
        float half = hysteresis * 0.5F;
        return wasFar ? distBlocks > within - half : distBlocks > within + half;
    }

    /** The first choice of an entity with no state yet: plain distance against the range. */
    public static boolean farFresh(float distBlocks, float within) {
        return distBlocks > within;
    }

    /**
     * The level of a draw: any bent hinge picks {@link #SMOOTH} (or {@link #LEAN} when {@code far}, or when smooth
     * meshes are off), only seat values pick {@link #SEAT}, nothing {@link #VANILLA}.
     */
    public static int pick(boolean bent, boolean seatOnly, boolean far) {
        if (bent) return far ? LEAN : SMOOTH;
        return seatOnly ? SEAT : VANILLA;
    }

    // ------------------------------------------------------------------------------------------------ one bent draw

    private int slot;
    private static final float[] SEAT_TMP = new float[4];

    /** The cache slot {@link #prepare} used. */
    public int slot() {
        return slot;
    }

    /**
     * One bent draw's choice and rebuild (render thread, no allocation): picks the level (spec section 7 rule 4;
     * {@code lod} null = smooth meshes off, always lean; {@code nearAlways} = the own view or no entity: always smooth),
     * and rebuilds the cache slot's moved positions and normals only when the slot is new, was built for another level, or
     * the hinge values changed. Counted by {@link RigMeshCounters}. Returns the level; the slot is {@link #slot()}.
     */
    public int prepare(RigMeshCache cache, int key, boolean nearAlways, float distBlocks, RigJoints.ZoneLod lod, RigChain chain,
                       float[] params, int hingeFloats, float[] work) {
        return prepare(cache, key, nearAlways, distBlocks, lod, chain, params, hingeFloats, work, true, -1);
    }

    /**
     * {@link #prepare} with the seat (part 6): {@code bent} = some hinge of the chain is bent (else the straight limb);
     * {@code seatAt} = index in {@code params} of the three seat floats (swing x, swing z, twist; radians; they are part
     * of the {@code hingeFloats} the cache compares), or -1. A straight limb with seat values draws the seat mesh; a bent
     * one the smooth mesh (the lean one beyond range, which has no seat rings: the seat is then left out); the seat is
     * applied after the hinge deform ({@link RigSeatMath#apply}). Returns the level.
     */
    public int prepare(RigMeshCache cache, int key, boolean nearAlways, float distBlocks, RigJoints.ZoneLod lod, RigChain chain,
                       float[] params, int hingeFloats, float[] work, boolean bent, int seatAt) {
        boolean seatOn = seatAt >= 0 && seatGeom != null
                && (params[seatAt] != 0F || params[seatAt + 1] != 0F || params[seatAt + 2] != 0F);
        int s = cache.slot(key);
        slot = s;
        boolean far;
        if (lod == null) {
            far = true;
        } else if (nearAlways) {
            far = false;
        } else if (cache.fresh(s)) {
            far = farFresh(distBlocks, lod.smoothWithinBlocks());
        } else {
            far = far(distBlocks, lod.smoothWithinBlocks(), lod.hysteresisBlocks(), cache.far(s));
        }
        cache.far(s, far);
        int level = pick(bent, seatOn, far);
        if (level == VANILLA) throw new IllegalStateException("prepare of a straight limb with no seat");
        if (bent && smooth == lean) level = LEAN; // no zones for this part: one mesh, nothing to switch
        if (level == LEAN) seatOn = false;
        boolean stale = cache.level(s, level);
        float[] lastParams = cache.params(s);
        if (!cache.hit() || stale || changed(params, lastParams, hingeFloats)) {
            RigMesh mesh = mesh(level);
            float[] moved = cache.moved(s), normals = cache.normals(s);
            dev.movingcastle.castlelib.rig.math.RigMath.deform(mesh.positions, moved, mesh.positionCount(), chain, params, work,
                    mesh.zones);
            if (seatOn) {
                float[] g = seatGeom;
                if (Float.isNaN(g[2]) || Float.isNaN(g[3])) {
                    g = SEAT_TMP;
                    g[0] = seatGeom[0];
                    g[1] = seatGeom[1];
                    g[2] = -seatGeom[0];
                    g[3] = seatGeom[1];
                }
                RigSeatMath.apply(moved, mesh.positions, mesh.positionCount(), g, params[seatAt], params[seatAt + 1],
                        params[seatAt + 2]);
            }
            if (mesh.zoned()) {
                boolean twisted = false;
                for (int h = 0, hc = chain.hingeCount(); h < hc && !twisted; h++) {
                    twisted = Math.abs(params[3 * h + 2]) >= dev.movingcastle.castlelib.rig.math.RigMath.EPSILON;
                }
                RigQuadNormals.computeZoned(moved, mesh, normals, twisted);
            }
            else RigQuadNormals.compute(moved, mesh.quads, mesh.quadCount(), normals);
            System.arraycopy(params, 0, lastParams, 0, hingeFloats);
            RigMeshCounters.rebuild();
        }
        return level;
    }

    private static boolean changed(float[] params, float[] lastParams, int n) {
        for (int i = 0; i < n; i++) {
            if (params[i] != lastParams[i]) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------------------------------------ the wiring

    /** The seat a base part has: shoulder on arms, hip on legs, none on the body. */
    public static String seatOf(String basePart) {
        if (basePart.endsWith("_arm")) return "shoulder";
        if (basePart.endsWith("_leg")) return "hip";
        return null;
    }

    /** The part-space heights of the seat zone's rings of {@code part} (centre y 0), or null when it has no seat in the table. */
    public static float[] seatRingsFor(RigJoints joints, String part) {
        String seat = seatOf(RigChains.basePart(joints, part));
        RigJoints.Seat s = seat == null ? null : joints.seats().get(seat);
        if (s == null) return null;
        float[] ys = new float[s.steps() + 1];
        for (int j = 0; j <= s.steps(); j++) ys[j] = -s.rootPx() + j * (s.rootPx() + s.farPx()) / s.steps();
        return ys;
    }

    /**
     * The bend zones {@code joints} gives {@code part}'s chain (hinge i = {@code chains[base][i]}), with each zone's twist
     * span: {@code twist_span_px} (part-space y, to past-the-plane px) or {@code twist_share} (from the plane over that part
     * of the way to the next hinge or the far end), the {@code extra_rings_px} and the largest twist the hinge can take.
     * Null when no hinge of the chain has a zone.
     */
    public static RigMesh.Zones zonesFor(RigJoints joints, String part, RigChain chain) {
        String base = RigChains.basePart(joints, part);
        java.util.List<String> ids = joints.chains().get(base);
        if (ids == null || joints.zones().isEmpty()) return null;
        RigJoints.Joint spreadJoint = chain.spread() ? joints.spreadJoint(base) : null;
        if (spreadJoint != null) ids = spreadJoint.spread().zones(); // twist chain B: one zone key per hinge of the back
        int n = chain.hingeCount();
        RigMesh.Zones zones = new RigMesh.Zones(n);
        float dir = chain.farIsMaxY ? 1F : -1F;
        boolean any = false;
        for (int i = 0; i < n && i < ids.size(); i++) {
            RigJoints.Zone z = joints.zones().get(ids.get(i));
            if (z == null) continue;
            float[] w = null;
            if (!z.weights().isEmpty()) {
                w = new float[z.weights().size()];
                for (int k = 0; k < w.length; k++) w[k] = z.weights().get(k);
            }
            zones.set(i, z.rootPx(), z.farPx(), z.steps(), w, z.bulge());
            any = true;
            float h = chain.hingeY(i);
            float from = Float.NaN, to = Float.NaN;
            if (!Float.isNaN(z.twistFromPx()) && !Float.isNaN(z.twistToPx())) {
                from = dir * (z.twistFromPx() - h);
                to = dir * (z.twistToPx() - h);
                if (from > to) {
                    float t = from;
                    from = to;
                    to = t;
                }
            } else if (!Float.isNaN(z.twistShare()) && z.twistShare() > 0F) {
                float next = i + 1 < n ? chain.hingeY(i + 1) : (chain.farIsMaxY ? chain.maxY : chain.minY);
                from = 0F;
                to = z.twistShare() * Math.abs(next - h);
                // PROVISIONAL(smooth-joints): 0.81 of 3..7 is 6.24, the next hinge's zone starts at 6.25 (spec section 4);
                // a span end within 0.02 px of that start is taken to be it, so no 0.01 px sliver ring is cut.
                RigJoints.Zone nz = i + 1 < n && i + 1 < ids.size() ? joints.zones().get(ids.get(i + 1)) : null;
                if (nz != null) {
                    float start = dir * ((next - dir * nz.rootPx()) - h);
                    if (Math.abs(to - start) <= SPAN_SNAP_PX) to = start;
                }
            }
            // 0.8.11: a span ending at a seam stops at the seam's near ring (SEAM_GAP before the plane), so the strip to it is
            // not a 0.001 px sliver and the rings stay in order (RigMesh merges the two)
            if (i + 1 < n && chain.seam(i + 1)) {
                float nearPast = Math.abs(chain.hingeY(i + 1) - h) - RigMesh.SEAM_GAP;
                if (to > nearPast && from < nearPast) to = nearPast;
            }
            if (!(to > from)) continue;
            float[] extra = new float[z.extraRingsPx().size()];
            for (int k = 0; k < extra.length; k++) extra[k] = dir * (z.extraRingsPx().get(k) - h);
            float maxTw = spreadJoint != null
                    ? maxTwistDeg(joints, base, 0) * chain.shareTwist(i) // the back: this hinge takes its share of the whole twist
                    : maxTwistDeg(joints, base, i);
            zones.setTwist(i, from, to, extra, maxTw);
        }
        return any ? zones : null;
    }

    /** The largest twist (degrees) hinge {@code i} of {@code base} can take: the widest twist-channel axis writing it. */
    static float maxTwistDeg(RigJoints joints, String base, int hinge) {
        double max = 0;
        for (RigJoints.Joint j : joints.joints().values()) {
            if (joints.hingeIndex(base, j.id()) != hinge) continue;
            boolean onPart = false;
            for (java.util.List<String> names : j.parts().values()) onPart |= names.contains(base);
            if (!onPart) continue;
            for (RigJoints.Axis a : j.axes()) {
                if (a.channel() == RigJoints.Channel.TWIST) max = Math.max(max, Math.max(Math.abs(a.min()), Math.abs(a.max())));
            }
        }
        // 0.8.11: the hinge a twist joint's cap names takes up to the cap's table value (the override does not change the rings)
        for (RigJoints.Joint j : joints.joints().values()) {
            if (j.twistCap() == null || joints.capHingeIndex(base, j.id()) != hinge) continue;
            boolean onPart = false;
            for (java.util.List<String> names : j.parts().values()) onPart |= names.contains(base);
            if (onPart) max = Math.max(max, j.twistCap().deg());
        }
        return (float) max;
    }
}
