package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.mixin.client.rig.CubeDefinitionAccessor;
import dev.movingcastle.castlelib.mixin.client.rig.CubeDeformationAccessor;
import dev.movingcastle.castlelib.mixin.client.rig.LayerDefinitionAccessor;
import dev.movingcastle.castlelib.mixin.client.rig.MaterialDefinitionAccessor;
import dev.movingcastle.castlelib.mixin.client.rig.ModelPartAccessor;
import dev.movingcastle.castlelib.mixin.client.rig.PartDefinitionAccessor;
import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.math.RigChain;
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

import java.util.List;
import java.util.Set;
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
    private static volatile RigJoints joints;

    private RigLayers() {
    }

    /** Opts a layer in. Call at client setup, before the first resource reload bakes the layers. */
    public static void register(ModelLayerLocation layer) {
        LAYERS.add(layer);
    }

    public static boolean isRegistered(ModelLayerLocation layer) {
        return LAYERS.contains(layer);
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
        if (!LAYERS.contains(layer) || !active()) return root;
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
        CubeDeformationAccessor g = (CubeDeformationAccessor) c.castlelib$grow();
        // as vanilla CubeDefinition.bake: int texture origin, texture size times the cube's texScale
        return new RigCube((RigPart) (Object) part, chain, (int) c.castlelib$texCoord().u(), (int) c.castlelib$texCoord().v(),
                o.x(), o.y(), o.z(), d.x(), d.y(), d.z(), g.castlelib$growX(), g.castlelib$growY(), g.castlelib$growZ(),
                c.castlelib$mirror(), (float) texW * c.castlelib$texScale().u(), (float) texH * c.castlelib$texScale().v(),
                c.castlelib$visibleFaces());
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
