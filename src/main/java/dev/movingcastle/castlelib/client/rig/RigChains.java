package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.math.RigChain;
import dev.movingcastle.castlelib.rig.math.RigMesh;
import dev.movingcastle.castlelib.rig.math.RigTaper;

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
        RigChain out = anySeam ? RigChain.ofSeams(minX, minY, minZ, maxX, maxY, maxZ, !FAR_UP.contains(base), hinges, seams)
                : RigChain.of(minX, minY, minZ, maxX, maxY, maxZ, !FAR_UP.contains(base), hinges);
        if (anySeam) { // a seam with a zone in the table is blended: it keeps its turn order, the part is not cut (the wrist)
            boolean[] blended = new boolean[hinges.length];
            for (int i = 0; i < hinges.length; i++) blended[i] = seams[i] && joints.zones().containsKey(chain.get(i));
            out = out.withBlended(blended);
        }
        return out.withTaper(taperFor(joints, base, out));
    }

    /**
     * 0.8.11 (lq-310): the limb narrowing of {@code chain}'s cube from the table's {@code limb_taper} for base part
     * {@code base} (an overlay or armour cube passes its base part, as it takes its chain); null when the part has no limb
     * entry. Knots in increasing part-space y: the root end, each hinge plane (a seam: its near ring at {@code h -
     * SEAM_GAP} then its far ring at {@code h + SEAM_GAP}, each side's own end of the chain), the far end.
     */
    public static RigTaper taperFor(RigJoints joints, String base, RigChain chain) {
        RigJoints.LimbTaper lt = joints.limbTaper();
        if (lt == null) return null;
        RigJoints.LimbTaper.Limb limb = lt.limbOf(base);
        if (limb == null) return null;
        int n = chain.hingeCount();
        float[] ys = new float[2 * n + 2], rs = new float[2 * n + 2];
        int k = 0;
        ys[k] = chain.farIsMaxY ? chain.minY : chain.maxY;
        rs[k++] = limb.girth().get("root")[0];
        for (int i = 0; i < n; i++) {
            if (chain.bound(i)) continue; // hand-grip-axis: the hinge at the same height adds no knot
            float[] g = limb.girth().get(limb.chain().get(i));
            float h = chain.hingeY(i);
            RigJoints.Zone zone = joints.zones().get(limb.chain().get(i));
            if (chain.cut(i)) {
                float d = chain.farIsMaxY ? RigMesh.SEAM_GAP : -RigMesh.SEAM_GAP;
                ys[k] = h - d;
                rs[k++] = g[0];
                ys[k] = h + d;
                rs[k++] = g[1];
            } else if (zone != null && g[0] != g[1]) {
                // a smooth joint with a [near, far] girth (the wrist, hand-grip-axis): the near ratio at the zone's near ring,
                // the far one at its far ring, linear across the zone
                float sgn = chain.farIsMaxY ? 1F : -1F;
                ys[k] = h - sgn * zone.rootPx();
                rs[k++] = g[0];
                ys[k] = h + sgn * zone.farPx();
                rs[k++] = g[1];
            } else {
                ys[k] = h;
                rs[k++] = g[0];
            }
        }
        ys[k] = chain.farIsMaxY ? chain.maxY : chain.minY;
        rs[k++] = limb.girth().get("end")[0];
        float[] y = java.util.Arrays.copyOf(ys, k), r = java.util.Arrays.copyOf(rs, k);
        if (!chain.farIsMaxY) {
            for (int a = 0, b = k - 1; a < b; a++, b--) {
                float t = y[a];
                y[a] = y[b];
                y[b] = t;
                t = r[a];
                r[a] = r[b];
                r[b] = t;
            }
        }
        return new RigTaper(lt.slight(), y, r);
    }
}
