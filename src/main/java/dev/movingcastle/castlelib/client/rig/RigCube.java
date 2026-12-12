/*
 * Adapted from Bendable Cuboids (MIT, Copyright (c) 2022 KosmX); changed by k1ngofpentacles: BendableCuboid's idea of
 * a ModelPart.Cube subclass whose compile override falls back to vanilla's compile while straight (Sodium's fast path)
 * and otherwise draws its own quads with per-quad normals from the moved positions (Quad.render), kept; the mesh is a
 * RigMesh cut at a chain of hinge planes, the hinge values are read from the owning part at draw time, the moved
 * positions and normals are cached in flat arrays and rebuilt only when the values change; no allocation per frame.
 * Licence: licenses/bendable-cuboids.txt.
 */
package dev.movingcastle.castlelib.client.rig;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.math.RigChain;
import dev.movingcastle.castlelib.rig.math.RigMath;
import dev.movingcastle.castlelib.rig.math.RigMesh;
import dev.movingcastle.castlelib.rig.math.RigTaper;
import dev.movingcastle.castlelib.rig.math.RigTwistSplit;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.Direction;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;

/**
 * Rig P1: a hinged cube baked into an opted-in layer ({@link RigLayers}). Straight (every hinge value below
 * {@link RigMath#EPSILON}, or the part never had hinges set): vanilla {@code super.compile}. Bent: a {@link RigMesh}
 * positions deformed by {@link RigMath#deform} into a cached array, normals per quad, then the quads. Rig P2: the cache
 * is keyed by the entity being drawn ({@link RigMeshCache}, 16 keys LRU, 4..64 set at bake for a skeleton layer), rebuilt only when that entity's hinge values
 * change. Smooth joints part 5: three meshes a cube ({@link RigMeshLevels}: seat, smooth, lean), the level chosen per bent
 * draw by distance (smooth within {@code zone_lod}, lean beyond, always smooth in the own view) and part of what the cache
 * slot was built for; {@link RigMeshCounters} count rebuilds, quads and nanoseconds. Render thread only.
 */
public final class RigCube extends ModelPart.Cube {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");

    private static final RigJoints.ZoneLod ALWAYS_SMOOTH = new RigJoints.ZoneLod(Float.MAX_VALUE, 0F);

    private final RigPart owner;
    private final RigChain chain;
    private final int hingeFloats;
    private final float[] padded;
    /** The hinge values and the seat floats after them, as the cache compares them (part 6). */
    private final float[] withSeat;
    private final int cacheCapacity;
    private final float[] work = new float[RigMath.WORK_SIZE];
    private final Vector3f scratch = new Vector3f();
    // what the meshes are rebuilt from when joints.json changes (F3+T)
    private final int texU, texV, mask;
    private final float growX, growY, growZ, texWidth, texHeight;
    private final boolean mirror;
    /** lq-440 D1c: what the own-body twin is built from, and the twin (null until the own-body draw first needs it; a twin has none). */
    private final float originX, originY, originZ, dimX, dimY, dimZ;
    private final Set<Direction> faces;
    private RigCube ownViewTwin;
    private boolean isOwnViewTwin;
    /** The part whose zones the table gives this cube (null = no table wiring: today's mesh, or the explicit zones). */
    private final String zonePart;
    private RigMeshLevels levels;
    private RigJoints builtFrom;
    /** The capped twist split of this part ({@link RigTwistSplit}); {@code splitTwist} -1 = the part has none (no per-frame cost). */
    private int splitTwist = -1, splitCap = -1;
    private float splitDeg;
    /**
     * 0.8.11 (lq-310) the limb narrowing: {@code taperBits} is {@link RigTaper#overrideBits()} as the levels were built with
     * (a different value rebuilds them, one int compare per compile); {@code taperDrawn} = the built meshes are narrower
     * than the vanilla box, so a straight limb draws its mesh too (else a limb would jump narrower as it starts to bend).
     */
    private int taperBits;
    private boolean taperDrawn;
    /** Rig P2: deformed positions, normals and the hinge values they were built from, per entity being drawn. */
    private RigMeshCache cache;

    public RigCube(RigPart owner, RigChain chain, int texU, int texV, float originX, float originY, float originZ,
                   float dimX, float dimY, float dimZ, float growX, float growY, float growZ, boolean mirror,
                   float texWidth, float texHeight, Set<Direction> visibleFaces) {
        this(owner, chain, texU, texV, originX, originY, originZ, dimX, dimY, dimZ, growX, growY, growZ, mirror, texWidth,
                texHeight, visibleFaces, RigMeshCache.CAPACITY);
    }

    /** Bone chain part 3: {@code cacheCapacity} keys in this cube's mesh cache (clamped 4..64). */
    public RigCube(RigPart owner, RigChain chain, int texU, int texV, float originX, float originY, float originZ,
                   float dimX, float dimY, float dimZ, float growX, float growY, float growZ, boolean mirror,
                   float texWidth, float texHeight, Set<Direction> visibleFaces, int cacheCapacity) {
        this(owner, chain, texU, texV, originX, originY, originZ, dimX, dimY, dimZ, growX, growY, growZ, mirror, texWidth,
                texHeight, visibleFaces, cacheCapacity, (RigMesh.Zones) null);
    }

    /** Smooth joints part 3: {@code zones} (null = today's rings) cut bend zones into the mesh (the smooth mesh only). */
    public RigCube(RigPart owner, RigChain chain, int texU, int texV, float originX, float originY, float originZ,
                   float dimX, float dimY, float dimZ, float growX, float growY, float growZ, boolean mirror,
                   float texWidth, float texHeight, Set<Direction> visibleFaces, int cacheCapacity, RigMesh.Zones zones) {
        this(owner, chain, texU, texV, originX, originY, originZ, dimX, dimY, dimZ, growX, growY, growZ, mirror, texWidth,
                texHeight, visibleFaces, cacheCapacity, zones, null);
    }

    /**
     * Smooth joints part 5: the zones, twist spans and seat rings of base or overlay part {@code zonePart} come from
     * joints.json ({@link RigMeshLevels#build}), rebuilt when the table is reloaded. Null {@code zonePart} = today's mesh.
     * RigLayers' {@code cube} passes the part's name here (the one line of wiring; see the part 5 notes).
     */
    public RigCube(RigPart owner, RigChain chain, int texU, int texV, float originX, float originY, float originZ,
                   float dimX, float dimY, float dimZ, float growX, float growY, float growZ, boolean mirror,
                   float texWidth, float texHeight, Set<Direction> visibleFaces, int cacheCapacity, String zonePart) {
        this(owner, chain, texU, texV, originX, originY, originZ, dimX, dimY, dimZ, growX, growY, growZ, mirror, texWidth,
                texHeight, visibleFaces, cacheCapacity, null, zonePart);
    }

    private RigCube(RigPart owner, RigChain chain, int texU, int texV, float originX, float originY, float originZ,
                    float dimX, float dimY, float dimZ, float growX, float growY, float growZ, boolean mirror,
                    float texWidth, float texHeight, Set<Direction> visibleFaces, int cacheCapacity, RigMesh.Zones zones,
                    String zonePart) {
        super(texU, texV, originX, originY, originZ, dimX, dimY, dimZ, growX, growY, growZ, mirror, texWidth, texHeight,
                visibleFaces);
        this.owner = owner;
        this.chain = chain;
        this.originX = originX;
        this.originY = originY;
        this.originZ = originZ;
        this.dimX = dimX;
        this.dimY = dimY;
        this.dimZ = dimZ;
        this.faces = visibleFaces;
        int m = 0;
        for (Direction d : visibleFaces) m |= 1 << d.ordinal(); // RigMesh face bits are in Direction ordinal order
        this.mask = m;
        this.texU = texU;
        this.texV = texV;
        this.growX = growX;
        this.growY = growY;
        this.growZ = growZ;
        this.texWidth = texWidth;
        this.texHeight = texHeight;
        this.mirror = mirror;
        this.zonePart = zonePart;
        this.cacheCapacity = cacheCapacity;
        this.hingeFloats = chain.hingeCount() * 3;
        this.padded = new float[hingeFloats];
        this.withSeat = new float[hingeFloats + 3];
        if (zonePart != null) {
            buildLevels(RigJointsReloader.current());
        } else {
            this.levels = RigMeshLevels.explicit(chain, texU, texV, growX, growY, growZ, mirror, texWidth, texHeight, mask, zones);
            this.builtFrom = null;
            this.cache = new RigMeshCache(levels.maxPositionFloats(), levels.maxNormalFloats(), hingeFloats + 3, cacheCapacity);
        }
    }

    /** (Re)builds the three meshes from {@code joints}; a zone the cube cannot hold leaves this cube on today's mesh (one WARN). */
    private void buildLevels(RigJoints joints) {
        RigMeshLevels built;
        // 0.8.11: the narrowing comes from the table in hand (so F3+T re-derives it), on a copy of the chain the meshes use
        RigTaper taper = null;
        try {
            if (joints != null) taper = RigChains.taperFor(joints, RigChains.basePart(joints, zonePart), chain);
        } catch (IllegalArgumentException e) { // T19: a profile the table cannot make: this part draws unnarrowed
            LOGGER.warn("[castlelib] rig: narrowing of part {} left out ({})", zonePart, e.getMessage());
        }
        RigChain meshChain;
        try {
            meshChain = chain.withTaper(taper);
        } catch (IllegalArgumentException e) {
            LOGGER.warn("[castlelib] rig: narrowing of part {} left out ({})", zonePart, e.getMessage());
            taper = null;
            meshChain = chain.withTaper(null);
        }
        taperBits = RigTaper.overrideBits();
        taperDrawn = taper != null && taper.slight() > 0F;
        try {
            built = RigMeshLevels.build(joints, zonePart, meshChain, texU, texV, growX, growY, growZ, mirror, texWidth, texHeight, mask);
        } catch (IllegalArgumentException e) {
            LOGGER.warn("[castlelib] rig: zones of part {} left out ({})", zonePart, e.getMessage());
            built = RigMeshLevels.build(null, zonePart, meshChain, texU, texV, growX, growY, growZ, mirror, texWidth, texHeight, mask);
        }
        this.levels = built;
        this.builtFrom = joints;
        deriveSplit(joints);
        this.cache = new RigMeshCache(built.maxPositionFloats(), built.maxNormalFloats(), hingeFloats + 3, cacheCapacity);
    }

    /**
     * 0.8.11: the capped twist this part's base part has (a twist joint with {@code twist_cap}, e.g. the forearm on the
     * arm and its sleeve), found once per table: the stored twist hinge, the cap hinge, the table's cap. -1 = none.
     */
    private void deriveSplit(RigJoints joints) {
        splitTwist = -1;
        splitCap = -1;
        splitDeg = 0F;
        if (zonePart == null || joints == null) return;
        String base = RigChains.basePart(joints, zonePart);
        for (RigJoints.Joint j : joints.joints().values()) {
            if (j.twistCap() == null) continue;
            boolean onPart = false;
            for (java.util.List<String> names : j.parts().values()) onPart |= names.contains(base);
            if (!onPart) continue;
            int tw = joints.hingeIndex(base, j.id()), cap = joints.capHingeIndex(base, j.id());
            if (tw < 0 || cap < 0 || tw == cap || tw >= chain.hingeCount() || cap >= chain.hingeCount()) continue;
            splitTwist = tw;
            splitCap = cap;
            splitDeg = j.twistCap().deg();
            return;
        }
    }

    public RigChain chain() {
        return chain;
    }

    /** The cube's three meshes (tests, debug). */
    public RigMeshLevels levels() {
        return levels;
    }

    @Override
    public void compile(PoseStack.Pose pose, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
        // lq-440 D1c: one static boolean read when idle; the own-body draw draws the torso's face-filtered twin instead
        if (OwnBodyDraw.drawing() && !isOwnViewTwin && OwnBodyMath.isTorsoPart(zonePart)) {
            RigCube t = ownViewTwin;
            if (t == null) {
                // DECIDED(own-armour-grow-cap), USER 2026-12-11 "Thinner on your own body (Recommended)", passed "Passes, and close the notch": the twin's armour grow capped
                t = new RigCube(owner, chain, texU, texV, originX, originY, originZ, dimX, dimY, dimZ, OwnBodyMath.ownViewGrow(growX),
                        OwnBodyMath.ownViewGrow(growY), OwnBodyMath.ownViewGrow(growZ), mirror,
                        texWidth, texHeight, OwnBodyMath.facesFor(faces, true, zonePart), cacheCapacity, zonePart);
                t.isOwnViewTwin = true;
                ownViewTwin = t;
            }
            t.compile(pose, buffer, packedLight, packedOverlay, color);
            return;
        }
        float[] params = owner.castlelib$hinges();
        if (params != null && params.length < hingeFloats) { // a longer chain than the part's array so far: rest are 0
            System.arraycopy(params, 0, padded, 0, params.length);
            java.util.Arrays.fill(padded, params.length, hingeFloats, 0F);
            params = padded;
        }
        boolean bent = params != null && !RigMath.isStraight(chain, params);
        // 0.8.11: the override of the narrowing changed (live tuning): rebuild the meshes once, here
        // T11: the table-reload check runs before the untapered early return, so a reload that adds limb_taper narrows at once
        RigJoints table = null;
        if (zonePart != null) {
            table = RigJointsReloader.current();
            if (table != builtFrom || RigTaper.overrideBits() != taperBits) buildLevels(table);
        }
        int key = RigMeshCache.drawing();
        // part 6: the seat's three floats (hinge array slot 5); never in the own view or with no entity (no body to sit on)
        boolean seat = false;
        if (key >= 0 && params != null && levels.seatCapable() && params.length >= RigSeatMath.FLOAT_AT + 3) {
            seat = params[RigSeatMath.FLOAT_AT] != 0F || params[RigSeatMath.FLOAT_AT + 1] != 0F
                    || params[RigSeatMath.FLOAT_AT + 2] != 0F;
        }
        if (!bent && !seat && !taperDrawn) {
            super.compile(pose, buffer, packedLight, packedOverlay, color);
            return;
        }
        // part 8 (triage row 8): the clock runs only while the rig debug is on (dump or override), the counters' only reader
        boolean timed = RigDebug.isActive() || dev.movingcastle.castlelib.client.anim.AnimBench.ON; // part E: the crowd bench reads the nanos too
        long t0 = timed ? System.nanoTime() : 0L;
        RigJoints.ZoneLod lod = ALWAYS_SMOOTH; // explicit zones (no table): the smooth mesh at any distance, as part 3 drew
        if (zonePart != null) {
            lod = table.zoneLod();
            if (seat && !levels.seatCapable()) { // the reloaded table has no seat for this part
                seat = false;
                if (!bent && !taperDrawn) {
                    super.compile(pose, buffer, packedLight, packedOverlay, color);
                    return;
                }
            }
        }
        if (!bent && !seat) { // reached only with a narrowed limb at rest
            if (!taperDrawn) { // the table was reloaded to one with no narrowing for this part
                super.compile(pose, buffer, packedLight, packedOverlay, color);
                return;
            }
            drawRest(pose, buffer, packedLight, packedOverlay, color, timed, t0);
            return;
        }
        // the cache compares the hinge values and the seat's three floats after them
        System.arraycopy(params, 0, withSeat, 0, hingeFloats);
        if (seat) System.arraycopy(params, RigSeatMath.FLOAT_AT, withSeat, hingeFloats, 3);
        else java.util.Arrays.fill(withSeat, hingeFloats, hingeFloats + 3, 0F);
        // 0.8.11: the drawn copy carries the forearm's capped share on the elbow (the stored array keeps all of it on the wrist)
        if (splitTwist >= 0) RigTwistSplit.split(withSeat, splitTwist, splitCap, RigTwistSplit.capRad(splitDeg));
        Matrix4f m = pose.pose();
        // the own view (first-person pass: the complement of the id) and anything with no entity is always near
        boolean near = key == RigMeshCache.NO_ENTITY || key < 0;
        float dist = 0F;
        if (!near && lod != null && lod != ALWAYS_SMOOTH) dist = (float) Math.sqrt(m.m30() * m.m30() + m.m31() * m.m31() + m.m32() * m.m32());
        int level = levels.prepare(cache, key, near, dist, lod, chain, withSeat, hingeFloats + 3, work,
                bent, seat ? hingeFloats : -1);
        int s = levels.slot();
        RigMesh mesh = levels.mesh(level);
        float[] moved = cache.moved(s), normals = cache.normals(s);
        Vector3f v = scratch;
        int[] quads = mesh.quads;
        float[] uvs = mesh.uvs;
        if (mesh.zoned()) {
            int nq = mesh.quadCount(), base = nq * 3, drawn = 0;
            for (int q = 0; q < nq; q++) {
                if (!RigQuadNormals.drawn(normals, q)) continue; // zero area or turned inside out
                drawn++;
                for (int i = 0; i < 4; i++) {
                    int p = quads[q * 4 + i] * 3;
                    int nb = base + q * 12 + i * 3;
                    pose.transformNormal(normals[nb], normals[nb + 1], normals[nb + 2], v);
                    float nx = v.x(), ny = v.y(), nz = v.z();
                    m.transformPosition(moved[p] / 16.0F, moved[p + 1] / 16.0F, moved[p + 2] / 16.0F, v);
                    buffer.addVertex(v.x(), v.y(), v.z(), color, uvs[q * 8 + i * 2], uvs[q * 8 + i * 2 + 1], packedOverlay,
                            packedLight, nx, ny, nz);
                }
            }
            RigMeshCounters.quads(drawn); // part 8 (triage row 7): drawn quads only, skipped ones not counted
            if (timed) RigMeshCounters.nanos(System.nanoTime() - t0);
            return;
        }
        RigMeshCounters.quads(mesh.quadCount());
        for (int q = 0, n = mesh.quadCount(); q < n; q++) {
            pose.transformNormal(normals[q * 3], normals[q * 3 + 1], normals[q * 3 + 2], v);
            float nx = v.x(), ny = v.y(), nz = v.z();
            for (int i = 0; i < 4; i++) {
                int p = quads[q * 4 + i] * 3;
                m.transformPosition(moved[p] / 16.0F, moved[p + 1] / 16.0F, moved[p + 2] / 16.0F, v);
                buffer.addVertex(v.x(), v.y(), v.z(), color, uvs[q * 8 + i * 2], uvs[q * 8 + i * 2 + 1], packedOverlay,
                        packedLight, nx, ny, nz);
            }
        }
        if (timed) RigMeshCounters.nanos(System.nanoTime() - t0);
    }

    /**
     * 0.8.11 (lq-310): a straight, unseated narrowed limb. The profile is linear between its knots and the lean mesh's rings
     * sit on them, so the lean mesh at rest is the smooth mesh's surface: its rest positions and normals (kept, computed once)
     * go through the pose matrix. No {@code levels.prepare}, no cache slot, no deform; at any distance and in the own view.
     */
    private void drawRest(PoseStack.Pose pose, VertexConsumer buffer, int packedLight, int packedOverlay, int color,
                          boolean timed, long t0) {
        RigMesh mesh = levels.lean;
        float[] pos = mesh.positions, normals = levels.restNormals();
        int[] quads = mesh.quads;
        float[] uvs = mesh.uvs;
        Matrix4f m = pose.pose();
        Vector3f v = scratch;
        int n = mesh.quadCount();
        RigMeshCounters.quads(n);
        for (int q = 0; q < n; q++) {
            pose.transformNormal(normals[q * 3], normals[q * 3 + 1], normals[q * 3 + 2], v);
            float nx = v.x(), ny = v.y(), nz = v.z();
            for (int i = 0; i < 4; i++) {
                int p = quads[q * 4 + i] * 3;
                m.transformPosition(pos[p] / 16.0F, pos[p + 1] / 16.0F, pos[p + 2] / 16.0F, v);
                buffer.addVertex(v.x(), v.y(), v.z(), color, uvs[q * 8 + i * 2], uvs[q * 8 + i * 2 + 1], packedOverlay,
                        packedLight, nx, ny, nz);
            }
        }
        if (timed) RigMeshCounters.nanos(System.nanoTime() - t0);
    }
}
