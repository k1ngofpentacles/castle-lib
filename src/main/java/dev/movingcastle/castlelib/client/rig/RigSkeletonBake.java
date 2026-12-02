package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigSkeleton;
import dev.movingcastle.castlelib.rig.math.RigChain;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bone chain part 2 (lq-73): the decision half of a skeleton layer's bake, with no Minecraft classes (so the headless
 * tests reach it). For each bone of the skeleton the model is asked what is at the part path ({@link Source}); a bone
 * whose path is missing, whose part has not exactly one cube, or whose hinge lies outside the cube stays rigid, with one
 * WARN. {@link RigLayers} supplies the {@link Source} from the layer definition and swaps in a {@code RigCube} for each
 * chain returned.
 */
public final class RigSkeletonBake {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");

    private RigSkeletonBake() {
    }

    /** What the model has at a part path ({@code a/b} = {@code root.getChild("a").getChild("b")}). */
    public interface Source {
        /** The cube count of the part at {@code path}, or -1 when the path does not exist. */
        int cubeCount(String path);

        /** The single cube's box {@code {minX, minY, minZ, maxX, maxY, maxZ}} (part space, px); only for a count of 1. */
        float[] extent(String path);
    }

    /** The chain for each bone that gets one, in skeleton order. Bones left rigid are absent. */
    public static Map<String, RigChain> plan(String layerName, RigSkeleton skeleton, Source source) {
        return plan(layerName, skeleton, source, null);
    }

    /** As above, also adding each WARN text to {@code warned} (may be null). */
    public static Map<String, RigChain> plan(String layerName, RigSkeleton skeleton, Source source, java.util.List<String> warned) {
        Map<String, RigChain> out = new LinkedHashMap<>();
        for (RigSkeleton.Bone bone : skeleton.bones().values()) {
            String path = bone.path();
            int n = source.cubeCount(path);
            if (n < 0) {
                warn(warned, "[castlelib] rig: layer {} skeleton {} bone {}: no such part; left rigid", layerName, skeleton.source(), path);
                continue;
            }
            if (n != 1) {
                warn(warned, "[castlelib] rig: layer {} skeleton {} bone {} has {} cubes, not 1; left rigid", layerName, skeleton.source(), path, n);
                continue;
            }
            float[] e = source.extent(path);
            try {
                out.put(path, bone.chain(e[0], e[1], e[2], e[3], e[4], e[5]));
            } catch (IllegalArgumentException ex) {
                warn(warned, "[castlelib] rig: layer {} skeleton {} bone {} left rigid ({})", layerName, skeleton.source(), path, ex.getMessage());
            }
        }
        return out;
    }

    private static void warn(java.util.List<String> warned, String format, Object... args) {
        LOGGER.warn(format, args);
        if (warned != null) warned.add(org.slf4j.helpers.MessageFormatter.arrayFormat(format, args).getMessage());
    }

    /**
     * Writes one hinge of a skeleton bone onto its part: degrees, clamped by the bone's hinge ranges, stored as radians.
     * False (nothing written) when the bone has no such hinge. No allocation.
     */
    public static boolean write(RigPart part, RigSkeleton.Bone bone, int hinge, float bendX, float bendZ, float twist) {
        if (hinge < 0 || hinge >= bone.hingeCount()) return false;
        RigSkeleton.Hinge h = bone.hinge(hinge);
        float bx = Math.max(h.min(0), Math.min(h.max(0), bendX));
        float bz = Math.max(h.min(1), Math.min(h.max(1), bendZ));
        float tw = Math.max(h.min(2), Math.min(h.max(2), twist));
        part.castlelib$setHinge(hinge, bx * RAD, bz * RAD, tw * RAD);
        return true;
    }

    private static final float RAD = (float) (Math.PI / 180.0);
}
