package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.math.RigChain;

import java.util.List;
import java.util.Set;

/**
 * Rig P1: which baked parts get a hinged cube, and the {@link RigChain} of each, from {@link RigJoints}. Pure (no
 * Minecraft classes), so the headless tests reach it.
 */
public final class RigChains {
    /**
     * The parts whose single cube is replaced on an opted-in layer: base parts and the player's overlays. Armour layers
     * come in P2.
     */
    public static final List<String> PARTS = List.of("right_arm", "left_arm", "right_sleeve", "left_sleeve", "right_leg",
            "left_leg", "right_pants", "left_pants", "body", "jacket");
    /**
     * Base parts whose far segment is the UPPER one (joints.json {@code joints.waist.far_segment}: the body pivot is at the
     * neck and the legs hang from y 12, so the upper half carries head and arms). Every other chain's far end is the
     * lower one. RigJoints keeps that field as prose only, so it is listed here.
     */
    private static final Set<String> FAR_UP = Set.of("body");

    private RigChains() {
    }

    /** The base part an overlay follows ({@code overlay_of}), or the part itself. */
    public static String basePart(RigJoints joints, String part) {
        return joints.overlayOf().getOrDefault(part, part);
    }

    /**
     * The chain of {@code part}'s cube (the un-grown box as baked, part space, px), its hinges at the base part's joints'
     * {@code hinge_px}. Null when the part has no chain. Throws IllegalArgumentException when a hinge lies outside the box
     * (a model whose cube does not match the table).
     */
    public static RigChain chainFor(RigJoints joints, String part, float minX, float minY, float minZ, float maxX,
                                    float maxY, float maxZ) {
        String base = basePart(joints, part);
        List<String> chain = joints.chains().get(base);
        if (chain == null || chain.isEmpty()) return null;
        RigJoints.Joint sj = joints.spreadJoint(base);
        if (sj != null) { // twist chain B: the back, one whole-back joint spread over three hinges
            RigJoints.Spread s = sj.spread();
            int n = s.hinges().size();
            float[] hy = new float[n], tw = new float[n], bx = new float[n], bz = new float[n];
            for (int i = 0; i < n; i++) {
                hy[i] = s.hinges().get(i);
                tw[i] = s.twist().get(i);
                bx[i] = s.bendX().get(i);
                bz[i] = s.bendZ().get(i);
            }
            return RigChain.ofSpread(minX, minY, minZ, maxX, maxY, maxZ, !FAR_UP.contains(base), hy, tw, bx, bz);
        }
        float[] hinges = new float[chain.size()];
        boolean[] seams = new boolean[hinges.length];
        boolean anySeam = false;
        for (int i = 0; i < hinges.length; i++) {
            RigJoints.Joint j = joints.joint(chain.get(i));
            if (j == null || Float.isNaN(j.hingePx()))
                throw new IllegalArgumentException("chain " + base + ": joint " + chain.get(i) + " has no hinge_px");
            hinges[i] = j.hingePx();
            seams[i] = j.seam();
            anySeam |= seams[i];
        }
        if (anySeam) return RigChain.ofSeams(minX, minY, minZ, maxX, maxY, maxZ, !FAR_UP.contains(base), hinges, seams);
        return RigChain.of(minX, minY, minZ, maxX, maxY, maxZ, !FAR_UP.contains(base), hinges);
    }
}
