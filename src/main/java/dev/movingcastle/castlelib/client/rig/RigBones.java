package dev.movingcastle.castlelib.client.rig;

import net.minecraft.client.model.geom.ModelPart;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bone chain part 2 (lq-73): poses the bones of a skeleton layer ({@link RigLayers#register(net.minecraft.client.model.geom.ModelLayerLocation,
 * net.minecraft.resources.ResourceLocation)}) directly. Client, render thread. No allocation per call.
 */
public final class RigBones {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");

    private RigBones() {
    }

    /**
     * Sets hinge {@code hinge} (root-out) of a bone's part: degrees, each clamped by the skeleton's range for that hinge
     * and channel. A part that is not a baked skeleton bone, or a hinge the bone does not have, is ignored (one DEBUG).
     * The value stays until set again or {@link #clear} (skeleton layers are not cleared by the humanoid setupAnim hook).
     */
    public static void set(ModelPart part, int hinge, float bendX, float bendZ, float twist) {
        var bone = RigLayers.bone(part);
        if (bone == null || !RigSkeletonBake.write((RigPart) (Object) part, bone, hinge, bendX, bendZ, twist)) {
            LOGGER.debug("[castlelib] rig: RigBones.set ignored (no skeleton bone or hinge {} on this part)", hinge);
        }
    }

    /** Straightens every bone of the skeleton layer whose baked root is {@code root}. Other roots: ignored. */
    public static void clear(ModelPart root) {
        RigLayers.Binding b = RigLayers.binding(root);
        if (b == null) {
            LOGGER.debug("[castlelib] rig: RigBones.clear on a part that is not a skeleton root; ignored");
            return;
        }
        for (ModelPart p : b.parts()) ((RigPart) (Object) p).castlelib$clearHinges();
    }
}
