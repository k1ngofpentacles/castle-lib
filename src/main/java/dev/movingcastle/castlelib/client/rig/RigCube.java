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
import dev.movingcastle.castlelib.rig.math.RigChain;
import dev.movingcastle.castlelib.rig.math.RigMath;
import dev.movingcastle.castlelib.rig.math.RigMesh;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.Direction;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Set;

/**
 * Rig P1: a hinged cube baked into an opted-in layer ({@link RigLayers}). Straight (every hinge value below
 * {@link RigMath#EPSILON}, or the part never had hinges set): vanilla {@code super.compile}. Bent: the {@link RigMesh}
 * positions deformed by {@link RigMath#deform} into a cached array, normals per quad, then the quads. Rig P2: the cache
 * is keyed by the entity being drawn ({@link RigMeshCache}, 16 keys LRU, 4..64 set at bake for a skeleton layer), rebuilt only when that entity's hinge values
 * change. Render thread only.
 */
public final class RigCube extends ModelPart.Cube {
    private final RigPart owner;
    private final RigChain chain;
    private final RigMesh mesh;
    private final int hingeFloats;
    private final float[] padded;
    /** Rig P2: deformed positions, normals and the hinge values they were built from, per entity being drawn. */
    private final RigMeshCache cache;
    private final float[] work = new float[RigMath.WORK_SIZE];
    private final Vector3f scratch = new Vector3f();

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
                texHeight, visibleFaces, cacheCapacity, null);
    }

    /** Smooth joints part 3: {@code zones} (null = today's rings) cut bend zones into the mesh; nothing passes them yet. */
    public RigCube(RigPart owner, RigChain chain, int texU, int texV, float originX, float originY, float originZ,
                   float dimX, float dimY, float dimZ, float growX, float growY, float growZ, boolean mirror,
                   float texWidth, float texHeight, Set<Direction> visibleFaces, int cacheCapacity, RigMesh.Zones zones) {
        super(texU, texV, originX, originY, originZ, dimX, dimY, dimZ, growX, growY, growZ, mirror, texWidth, texHeight,
                visibleFaces);
        this.owner = owner;
        this.chain = chain;
        int mask = 0;
        for (Direction d : visibleFaces) mask |= 1 << d.ordinal(); // RigMesh face bits are in Direction ordinal order
        this.mesh = RigMesh.build(chain, texU, texV, growX, growY, growZ, mirror, texWidth, texHeight, mask, zones);
        this.hingeFloats = chain.hingeCount() * 3;
        this.padded = new float[hingeFloats];
        int normalFloats = mesh.zoned() ? mesh.quadCount() * RigQuadNormals.ZONED_STRIDE : mesh.quadCount() * 3;
        this.cache = new RigMeshCache(mesh.positions.length, normalFloats, hingeFloats, cacheCapacity);
    }

    public RigChain chain() {
        return chain;
    }

    @Override
    public void compile(PoseStack.Pose pose, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
        float[] params = owner.castlelib$hinges();
        if (params != null && params.length < hingeFloats) { // a longer chain than the part's array so far: rest are 0
            System.arraycopy(params, 0, padded, 0, params.length);
            java.util.Arrays.fill(padded, params.length, hingeFloats, 0F);
            params = padded;
        }
        if (params == null ||RigMath.isStraight(chain, params)) {
            super.compile(pose, buffer, packedLight, packedOverlay, color);
            return;
        }
        int s = cache.slot(RigMeshCache.drawing());
        float[] moved = cache.moved(s), normals = cache.normals(s), lastParams = cache.params(s);
        if (!cache.hit() || changed(params, lastParams)) {
            RigMath.deform(mesh.positions, moved, mesh.positionCount(), chain, params, work, mesh.zones);
            if (mesh.zoned()) RigQuadNormals.computeZoned(moved, mesh, normals);
            else RigQuadNormals.compute(moved, mesh.quads, mesh.quadCount(), normals);
            System.arraycopy(params, 0, lastParams, 0, hingeFloats);
        }
        Matrix4f m = pose.pose();
        Vector3f v = scratch;
        int[] quads = mesh.quads;
        float[] uvs = mesh.uvs;
        if (mesh.zoned()) {
            int nq = mesh.quadCount(), base = nq * 3;
            for (int q = 0; q < nq; q++) {
                if (!RigQuadNormals.drawn(normals, q)) continue; // zero area or turned inside out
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
            return;
        }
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
    }

    private boolean changed(float[] params, float[] lastParams) {
        for (int i = 0; i < hingeFloats; i++) {
            if (params[i] != lastParams[i]) return true;
        }
        return false;
    }
}
