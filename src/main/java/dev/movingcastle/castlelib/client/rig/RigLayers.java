package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.mixin.client.rig.CubeDefinitionAccessor;
import dev.movingcastle.castlelib.mixin.client.rig.CubeDeformationAccessor;
import dev.movingcastle.castlelib.mixin.client.rig.LayerDefinitionAccessor;
import dev.movingcastle.castlelib.mixin.client.rig.MaterialDefinitionAccessor;
import dev.movingcastle.castlelib.mixin.client.rig.ModelPartAccessor;
import dev.movingcastle.castlelib.mixin.client.rig.PartDefinitionAccessor;
import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.math.RigChain;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDefinition;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.neoforged.fml.ModList;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.movingcastle.castlelib.rig.RigSkeleton;
import net.minecraft.resources.ResourceLocation;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rig P1: the opt-in layer registry and the bake. A layer registered with {@link #register(ModelLayerLocation)} (client
 * setup, before layers bake) has the single cube of each of {@link RigChains#PARTS} replaced by a {@link RigCube} when
 * {@code EntityModelSet.bakeLayer} bakes it ({@code EntityModelSetRigMixin}); every other layer and part stays vanilla.
 * Castle Lib registers {@code minecraft:player} and {@code player_slim}, and (rig P2) the four player armour layers
 * (inner and outer, wide and slim). With the Bendable Cuboids mod loaded nothing is
 * baked and no hinge is pushed (card E2, one INFO line).
 */
public final class RigLayers {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    public static final String BENDABLE_CUBOIDS = "bendable_cuboids";
    private static final Set<ModelLayerLocation> LAYERS = ConcurrentHashMap.newKeySet();
    private static final Map<ModelLayerLocation, ResourceLocation> SKELETON_LAYERS = new ConcurrentHashMap<>();
    private static final Map<ModelLayerLocation, Integer> SKELETON_CAPACITY = new ConcurrentHashMap<>();
    private static volatile RigJoints joints;

    private RigLayers() {
    }

    /** Opts a layer in. Call at client setup, before the first resource reload bakes the layers. */
    public static void register(ModelLayerLocation layer) {
        LAYERS.add(layer);
    }

    /**
     * Bone chain part 2 (lq-73): opts a non-humanoid layer in with a skeleton ({@code assets/<ns>/rig/skeletons/..json},
     * id {@code <ns>:<path>}). At bake each skeleton bone with exactly one cube gets a hinged cube; the humanoid part
     * list is not used for this layer. Posed through {@link RigBones}. Self-collision and armour copying stay off.
     */
    public static void register(ModelLayerLocation layer, ResourceLocation skeleton) {
        register(layer, skeleton, RigMeshCache.SKELETON_CAPACITY);
    }

    /**
     * As {@link #register(ModelLayerLocation, ResourceLocation)}, with the mesh-cache capacity of each bone cube of the
     * layer (bent entities of this layer kept at once per cube; clamped 4..64, default 32). Set it near the most bent
     * mobs of this type you expect in view: a crowd above the capacity rebuilds every frame (LRU thrash).
     */
    public static void register(ModelLayerLocation layer, ResourceLocation skeleton, int capacity) {
        SKELETON_LAYERS.put(layer, skeleton);
        SKELETON_CAPACITY.put(layer, RigMeshCache.clampCapacity(capacity));
    }

    /** The bake-time cache capacity of a skeleton layer's cubes (default when not registered). */
    public static int capacityOf(ModelLayerLocation layer) {
        return SKELETON_CAPACITY.getOrDefault(layer, RigMeshCache.SKELETON_CAPACITY);
    }

    public static boolean isRegistered(ModelLayerLocation layer) {
        return LAYERS.contains(layer) || SKELETON_LAYERS.containsKey(layer);
    }

    /** What a baked skeleton layer keeps: the skeleton and the part of each chained bone (for {@link RigBones#clear}). */
    record Binding(RigSkeleton skeleton, ModelPart[] parts, ResourceLocation id, RigBonePaths<ModelPart> paths) {
    }

    /** A model's skeleton root and what was baked for it (cached per model instance). */
    record Resolved(ModelPart root, Binding binding) {
    }

    private static final Resolved NONE = new Resolved(null, null);
    private static final Map<EntityModel<?>, Resolved> MODEL_ROOTS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ClassValue<Field[]> PART_FIELDS = new ClassValue<>() {
        @Override
        protected Field[] computeValue(Class<?> type) {
            java.util.ArrayList<Field> out = new java.util.ArrayList<>();
            for (Class<?> c = type; c != null && c != EntityModel.class && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (ModelPart.class.isAssignableFrom(f.getType()) && !Modifier.isStatic(f.getModifiers())) {
                        try {
                            f.setAccessible(true);
                            out.add(f);
                        } catch (RuntimeException e) {
                            LOGGER.debug("[castlelib] rig: model field {} not readable ({})", f, e.toString());
                        }
                    }
                }
            }
            return out.toArray(new Field[0]);
        }
    };

    /**
     * Bone chain part 3: the skeleton root a model draws, or null (not a skeleton model). Resolved once per model
     * instance (a hierarchical model's {@code root()}, else its {@code ModelPart} fields, each a baked root or a direct
     * child of one), then one synchronized map read per call. No work at all while no skeleton layer is baked.
     */
    static Resolved resolve(EntityModel<?> model) {
        if (ROOTS.isEmpty()) return null;
        Resolved r = MODEL_ROOTS.get(model);
        if (r == null) {
            r = find(model);
            MODEL_ROOTS.put(model, r);
        }
        return r == NONE ? null : r;
    }

    private static Resolved find(EntityModel<?> model) {
        if (model instanceof HierarchicalModel<?> h) {
            Resolved r = rootOf(h.root());
            if (r != null) return r;
        }
        for (Field f : PART_FIELDS.get(model.getClass())) {
            try {
                Object v = f.get(model);
                if (v instanceof ModelPart p) {
                    Resolved r = rootOf(p);
                    if (r != null) return r;
                }
            } catch (IllegalAccessException | RuntimeException e) {
                LOGGER.debug("[castlelib] rig: model field {} unreadable ({})", f, e.toString());
            }
        }
        return NONE;
    }

    /** {@code p} when it is a baked skeleton root, or the root it is a direct child of. */
    private static Resolved rootOf(ModelPart p) {
        if (p == null) return null;
        Binding b = ROOTS.get(p);
        if (b != null) return new Resolved(p, b);
        java.util.List<Map.Entry<ModelPart, Binding>> all;
        synchronized (ROOTS) {
            all = new java.util.ArrayList<>(ROOTS.entrySet());
        }
        for (Map.Entry<ModelPart, Binding> e : all) {
            ModelPart root = e.getKey();
            if (root != null && ((ModelPartAccessor) (Object) root).castlelib$children().containsValue(p)) {
                return new Resolved(root, e.getValue());
            }
        }
        return null;
    }

    /** The part at {@code path} under {@code root} when it is a baked bone, resolved once per (root, path). */
    static ModelPart bonePart(ModelPart root, Binding b, String path) {
        RigBonePaths<ModelPart> paths = b.paths();
        if (!paths.has(path)) {
            ModelPart p = walk(root, path);
            paths.put(path, p != null && BONES.get(p) != null ? p : null);
        }
        return paths.get(path);
    }

    /** Weak keys: a rebaked root (every resource reload) frees its entry. */
    private static final Map<ModelPart, Binding> ROOTS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ModelPart, RigSkeleton.Bone> BONES = Collections.synchronizedMap(new WeakHashMap<>());
    private static final boolean[] WARNED_MISSING = {false};

    static Binding binding(ModelPart root) {
        return ROOTS.get(root);
    }

    static RigSkeleton.Bone bone(ModelPart part) {
        return BONES.get(part);
    }

    /** The skeleton a baked root was built with, or null (not a skeleton layer). */
    public static RigSkeleton skeletonOf(ModelPart root) {
        Binding b = ROOTS.get(root);
        return b == null ? null : b.skeleton();
    }

    private static ModelPart walk(ModelPart root, String path) {
        ModelPart p = root;
        for (String s : path.split("/")) {
            if (!p.hasChild(s)) return null;
            p = p.getChild(s);
        }
        return p;
    }

    private static PartDefinition walk(PartDefinition root, String path) {
        PartDefinition p = root;
        for (String s : path.split("/")) {
            p = p.getChild(s);
            if (p == null) return null;
        }
        return p;
    }

    private static ModelPart bakeSkeleton(ModelLayerLocation layer, ResourceLocation id, LayerDefinition definition, ModelPart root) {
        RigSkeleton skeleton = RigSkeletonReloader.get(id);
        if (skeleton == null) {
            if (!WARNED_MISSING[0]) {
                WARNED_MISSING[0] = true;
                LOGGER.warn("[castlelib] rig: layer {} skeleton {} is not loaded; baked rigid (one WARN)", layer, id);
            }
            return root;
        }
        LayerDefinitionAccessor la = (LayerDefinitionAccessor) definition;
        MaterialDefinitionAccessor mat = (MaterialDefinitionAccessor) (Object) la.castlelib$material();
        PartDefinition rootDef = la.castlelib$mesh().getRoot();
        Map<String, RigChain> plan = RigSkeletonBake.plan(layer.toString(), skeleton, new RigSkeletonBake.Source() {
            @Override
            public int cubeCount(String path) {
                PartDefinition pd = walk(rootDef, path);
                ModelPart part = walk(root, path);
                if (pd == null || part == null) return -1;
                int a = ((PartDefinitionAccessor) pd).castlelib$cubes().size();
                int b = ((ModelPartAccessor) (Object) part).castlelib$cubes().size();
                return a == b ? a : -1;
            }

            @Override
            public float[] extent(String path) {
                CubeDefinitionAccessor c = (CubeDefinitionAccessor) (Object) ((PartDefinitionAccessor) walk(rootDef, path)).castlelib$cubes().get(0);
                Vector3f o = c.castlelib$origin(), d = c.castlelib$dimensions();
                return new float[]{o.x(), o.y(), o.z(), o.x() + d.x(), o.y() + d.y(), o.z() + d.z()};
            }
        });
        int capacity = capacityOf(layer);
        ModelPart[] parts = new ModelPart[plan.size()];
        int i = 0;
        for (Map.Entry<String, RigChain> e : plan.entrySet()) {
            ModelPart part = walk(root, e.getKey());
            CubeDefinition def = ((PartDefinitionAccessor) walk(rootDef, e.getKey())).castlelib$cubes().get(0);
            ((ModelPartAccessor) (Object) part).castlelib$setCubes(List.of(
                    cubeWith(part, e.getValue(), def, mat.castlelib$xTexSize(), mat.castlelib$yTexSize(), capacity)));
            BONES.put(part, skeleton.bone(e.getKey()));
            parts[i++] = part;
        }
        ROOTS.put(root, new Binding(skeleton, parts, id, new RigBonePaths<>()));
        LOGGER.debug("[castlelib] rig: layer {} baked {} skeleton bone(s), mesh cache {} per cube", layer, parts.length, capacity);
        return root;
    }

    /** False when the Bendable Cuboids mod is loaded (no baking, no hinge push). */
    public static boolean active() {
        return State.ACTIVE;
    }

    private static final class State {
        static final boolean ACTIVE = compute();

        private static boolean compute() {
            if (ModList.get() != null && ModList.get().isLoaded(BENDABLE_CUBOIDS)) {
                LOGGER.info("[castlelib] rig: {} is loaded; Castle Lib bakes no hinged cubes and pushes no hinges", BENDABLE_CUBOIDS);
                return false;
            }
            return true;
        }
    }

    /** The jar's joint table, read once (the bake must not wait for the reload listener). */
    private static RigJoints joints() {
        RigJoints j = joints;
        if (j == null) {
            j = RigJoints.loadBundled();
            joints = j;
        }
        return j;
    }

    /** Called from the bakeLayer wrap with vanilla's baked root: replaces the chained cubes for registered layers. */
    public static ModelPart bake(ModelLayerLocation layer, LayerDefinition definition, ModelPart root) {
        if (!active()) return root;
        ResourceLocation skeletonId = SKELETON_LAYERS.get(layer);
        if (skeletonId != null) {
            try {
                return bakeSkeleton(layer, skeletonId, definition, root);
            } catch (RuntimeException e) {
                LOGGER.warn("[castlelib] rig: layer {} left vanilla ({})", layer, e.toString());
                return root;
            }
        }
        if (!LAYERS.contains(layer)) return root;
        try {
            LayerDefinitionAccessor la = (LayerDefinitionAccessor) definition;
            MaterialDefinitionAccessor mat = (MaterialDefinitionAccessor) (Object) la.castlelib$material();
            PartDefinition rootDef = la.castlelib$mesh().getRoot();
            int baked = 0;
            for (String name : RigChains.PARTS) {
                if (!root.hasChild(name)) continue;
                PartDefinition pd = rootDef.getChild(name);
                if (pd == null) continue;
                List<CubeDefinition> defs = ((PartDefinitionAccessor) pd).castlelib$cubes();
                ModelPart part = root.getChild(name);
                ModelPartAccessor pa = (ModelPartAccessor) (Object) part;
                if (defs.size() != 1 || pa.castlelib$cubes().size() != 1) {
                    LOGGER.warn("[castlelib] rig: layer {} part {} has {} cubes, not 1; left vanilla", layer, name, defs.size());
                    continue;
                }
                RigCube cube = cube(part, name, defs.get(0), mat.castlelib$xTexSize(), mat.castlelib$yTexSize());
                if (cube == null) continue;
                pa.castlelib$setCubes(List.of(cube));
                baked++;
            }
            LOGGER.debug("[castlelib] rig: layer {} baked {} hinged cube(s)", layer, baked);
        } catch (RuntimeException e) {
            LOGGER.warn("[castlelib] rig: layer {} left vanilla ({})", layer, e.toString());
        }
        return root;
    }

    private static RigCube cube(ModelPart part, String name, CubeDefinition def, int texW, int texH) {
        CubeDefinitionAccessor c = (CubeDefinitionAccessor) (Object) def;
        Vector3f o = c.castlelib$origin(), d = c.castlelib$dimensions();
        RigChain chain;
        try {
            chain = RigChains.chainFor(joints(), name, o.x(), o.y(), o.z(), o.x() + d.x(), o.y() + d.y(), o.z() + d.z());
        } catch (IllegalArgumentException e) {
            LOGGER.warn("[castlelib] rig: part {} left vanilla ({})", name, e.getMessage());
            return null;
        }
        if (chain == null) return null;
        RigCube cube = cubeWith(part, chain, def, texW, texH, RigMeshCache.CAPACITY, name);
        growForSeat(part, name);
        return cube;
    }

    /**
     * Smooth joints part 6: a limb's hinge array is grown to the seat's slot at bake (the humanoid arrays keep 2 hinges
     * otherwise), so {@code copyHinges} never cuts the seat floats off when it copies into a part whose array is shorter.
     */
    private static void growForSeat(ModelPart part, String name) {
        String base = RigChains.basePart(joints(), name);
        if (!base.endsWith("_arm") && !base.endsWith("_leg")) return;
        RigPart rp = (RigPart) (Object) part;
        rp.castlelib$setHinge(RigSeatMath.HINGE, 1F, 0F, 0F);
        rp.castlelib$setHinge(RigSeatMath.HINGE, 0F, 0F, 0F);
    }

    private static RigCube cubeWith(ModelPart part, RigChain chain, CubeDefinition def, int texW, int texH, int capacity) {
        return cubeWith(part, chain, def, texW, texH, capacity, null);
    }

    private static RigCube cubeWith(ModelPart part, RigChain chain, CubeDefinition def, int texW, int texH, int capacity,
                                    String zonePart) {
        CubeDefinitionAccessor c = (CubeDefinitionAccessor) (Object) def;
        Vector3f o = c.castlelib$origin(), d = c.castlelib$dimensions();
        CubeDeformationAccessor g = (CubeDeformationAccessor) c.castlelib$grow();
        // as vanilla CubeDefinition.bake: int texture origin, texture size times the cube's texScale
        return new RigCube((RigPart) (Object) part, chain, (int) c.castlelib$texCoord().u(), (int) c.castlelib$texCoord().v(),
                o.x(), o.y(), o.z(), d.x(), d.y(), d.z(), g.castlelib$growX(), g.castlelib$growY(), g.castlelib$growZ(),
                c.castlelib$mirror(), (float) texW * c.castlelib$texScale().u(), (float) texH * c.castlelib$texScale().v(),
                c.castlelib$visibleFaces(), capacity, zonePart);
    }

    /** HEAD of HumanoidModel.setupAnim: zero the chained base parts' hinges, so a pose sets them each frame. */
    public static void clearHinges(HumanoidModel<?> m) {
        ((RigPart) (Object) m.body).castlelib$clearHinges();
        ((RigPart) (Object) m.rightArm).castlelib$clearHinges();
        ((RigPart) (Object) m.leftArm).castlelib$clearHinges();
        ((RigPart) (Object) m.rightLeg).castlelib$clearHinges();
        ((RigPart) (Object) m.leftLeg).castlelib$clearHinges();
    }

    /** RETURN of PlayerModel.setupAnim: the overlays take their limb's hinges (joints.json overlay_of). */
    public static void copyOverlayHinges(PlayerModel<?> m) {
        ((RigPart) (Object) m.rightSleeve).castlelib$copyHinges((RigPart) (Object) m.rightArm);
        ((RigPart) (Object) m.leftSleeve).castlelib$copyHinges((RigPart) (Object) m.leftArm);
        ((RigPart) (Object) m.rightPants).castlelib$copyHinges((RigPart) (Object) m.rightLeg);
        ((RigPart) (Object) m.leftPants).castlelib$copyHinges((RigPart) (Object) m.leftLeg);
        ((RigPart) (Object) m.jacket).castlelib$copyHinges((RigPart) (Object) m.body);
    }

    /**
     * Rig P2, RETURN of {@code HumanoidModel.copyPropertiesTo}: the target (an armour model) takes the source's hinges
     * where vanilla copies the angles (body, arms, legs; the head has no chain). Idle: five null checks.
     */
    public static void copyHinges(HumanoidModel<?> from, HumanoidModel<?> to) {
        ((RigPart) (Object) to.body).castlelib$copyHinges((RigPart) (Object) from.body);
        ((RigPart) (Object) to.rightArm).castlelib$copyHinges((RigPart) (Object) from.rightArm);
        ((RigPart) (Object) to.leftArm).castlelib$copyHinges((RigPart) (Object) from.leftArm);
        ((RigPart) (Object) to.rightLeg).castlelib$copyHinges((RigPart) (Object) from.rightLeg);
        ((RigPart) (Object) to.leftLeg).castlelib$copyHinges((RigPart) (Object) from.leftLeg);
    }

    /** Writes a table's stored hinges for base part {@code p} ({@link RigHingeTable#PARTS} index) to the model part. */
    public static void writeHinges(RigHingeTable table, int p, ModelPart part, float[] scratch) {
        table.hinges(p, scratch);
        RigPart rp = (RigPart) (Object) part;
        for (int h = 0; h < RigHingeTable.BASE_HINGES; h++) {
            rp.castlelib$setHinge(h, scratch[h * 3], scratch[h * 3 + 1], scratch[h * 3 + 2]);
        }
    }
}
