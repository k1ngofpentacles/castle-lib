package dev.movingcastle.castlelib.rig.math;

/**
 * Rig review finding 1 (docs/design/castle-lib-rig-review-2026-12-03.md): the figure comes down when the legs bend. Pure
 * (no Minecraft classes). For one leg it finds the lowest model-space y of the thigh, shin and foot boxes (eight corners
 * each), the same boxes and frames as tools/rig/ground_lint.py ({@code ground_offset}, fixture
 * tools/rig/fixtures/ground/ground.json); {@link #offset} is the px the whole figure is lowered so the lowest grounded
 * foot stands where a straight leg's sole is. Model space: px, y down. Client thread only (shared scratch arrays).
 *
 * <p>The leg is a two-hinge {@link RigChain} (knee, then ankle: joints.json {@code hinge_px}); the segment frames come
 * from {@link RigMath#farFrame}, no second hinge formula. The part angles are the leg's FINAL ones (the roll is already
 * written back into them by RigRoll).
 */
public final class RigGroundMath {
    /** The foot box is the leg cube's x and z grown by this much on each side (the ground lint: -2.05..2.05). */
    public static final float FOOT_GROW = 0.05F;
    /** The leg part's rest pivot y (vanilla HumanoidModel leg PartPose offset y); the straight sole is the cube height below it. */
    public static final float REST_PIVOT_Y = 12F;

    private static final float[] WORK = new float[RigMath.WORK_SIZE];
    private static final float[] M16 = new float[16];
    private static final float[] HINGES = new float[6];
    private static final double[] ROT = new double[3];

    private RigGroundMath() {
    }

    private static final float[] NO_INSET = new float[8];
    /** Per-chain kept insets (small round-robin; two legs and a test chain or two). Client thread only. */
    private static final int KEPT = 4;
    private static final RigChain[] KEPT_CHAIN = new RigChain[KEPT];
    private static final RigTaper[] KEPT_TAPER = new RigTaper[KEPT];
    private static final float[] KEPT_SLIGHT = new float[KEPT];
    private static final float[][] KEPT_INSET = new float[KEPT][8];
    private static int keptNext;

    /**
     * 0.8.11 (lq-310): how far each of the leg's four y planes (root, knee, ankle, end) is inset in x (0..3) and z (4..7), the
     * same absolute px the mesh insets its rings by ({@code half extent x (1 - f(y))}). All zero without a taper or with the
     * slight at 0. Kept per (chain, taper, slight in force): per call only an identity search and one float compare, no
     * profile interpolation and no allocation (the slight is the override or the table's, so the override is followed).
     */
    private static float[] insets(RigChain leg) {
        RigTaper t = leg.taper();
        if (t == null) return NO_INSET;
        float s = t.slight();
        if (s == 0F) return NO_INSET;
        for (int k = 0; k < KEPT; k++) {
            if (KEPT_CHAIN[k] == leg && KEPT_TAPER[k] == t && KEPT_SLIGHT[k] == s) return KEPT_INSET[k];
        }
        int k = keptNext;
        keptNext = (k + 1) % KEPT;
        float[] y = {leg.minY, leg.hingeY(0), leg.hingeY(1), leg.maxY};
        float hx = (leg.maxX - leg.minX) / 2F, hz = (leg.maxZ - leg.minZ) / 2F;
        for (int i = 0; i < 4; i++) {
            float d = 1F - t.factor(y[i]);
            KEPT_INSET[k][i] = hx * d;
            KEPT_INSET[k][4 + i] = hz * d;
        }
        KEPT_CHAIN[k] = leg;
        KEPT_TAPER[k] = t;
        KEPT_SLIGHT[k] = s;
        return KEPT_INSET[k];
    }

    /** The y a straight leg's sole stands at: the rest pivot plus the cube height. */
    public static float reference(RigChain leg) {
        return reference(leg, REST_PIVOT_Y);
    }

    /**
     * The y a straight leg's sole stands at for the leg's live pivot y: vanilla moves the pivot when crouching (12.2,
     * {@code HumanoidModel.setupAnim}), so straight legs keep vanilla's own height there too.
     */
    public static float reference(RigChain leg, float pivotY) {
        return pivotY + (leg.maxY - leg.minY);
    }

    /**
     * Lowest y (largest, y down) over the 8 corners of each of the leg's thigh, shin and foot boxes.
     *
     * @param leg    the leg's chain: hinges knee then ankle (two hinges), cube box in part space
     * @param pivotY the part's y (px)
     * @param xRot   final part angles, radians (vanilla ZYX order)
     * @param hinges {@code hinges[base .. base + 5]}: knee bend_x, bend_z, twist, ankle bend_x, bend_z, twist (radians); null = straight
     */
    public static float lowest(RigChain leg, float pivotY, float xRot, float yRot, float zRot, float[] hinges, int base) {
        if (leg.hingeCount() < 2) throw new IllegalArgumentException("a leg chain needs a knee and an ankle hinge");
        float[] p = HINGES;
        for (int i = 0; i < 6; i++) p[i] = hinges == null ? 0F : hinges[base + i];
        double cx = Math.cos(xRot), sx = Math.sin(xRot), cy = Math.cos(yRot), sy = Math.sin(yRot), cz = Math.cos(zRot), sz = Math.sin(zRot);
        // row 1 of Rz * Ry * Rx (the part's matrix, vanilla ModelPart.translateAndRotate)
        ROT[0] = sz * cy;
        ROT[1] = cz * cx + sz * sy * sx;
        ROT[2] = -cz * sx + sz * sy * cx;
        float knee = leg.hingeY(0), ankle = leg.hingeY(1);
        float[] in = insets(leg); // 0.8.11: x and z inset of the root, knee, ankle and end planes ([0..3] x, [4..7] z); zeros = flat
        float best = Float.NEGATIVE_INFINITY;
        for (int seg = 0; seg < 3; seg++) {
            RigMath.farFrame(leg, seg, p, M16, WORK);
            float y0 = seg == 0 ? leg.minY : seg == 1 ? knee : ankle;
            float y1 = seg == 0 ? knee : seg == 1 ? ankle : leg.maxY;
            float g = seg == 2 ? FOOT_GROW : 0F;
            for (int i = 0; i < 8; i++) {
                int plane = (i & 2) == 0 ? seg : seg + 1;
                float x = (i & 4) == 0 ? leg.minX - g + in[plane] : leg.maxX + g - in[plane];
                float y = (i & 2) == 0 ? y0 : y1;
                float z = (i & 1) == 0 ? leg.minZ - g + in[4 + plane] : leg.maxZ + g - in[4 + plane];
                float qx = M16[0] * x + M16[4] * y + M16[8] * z + M16[12];
                float qy = M16[1] * x + M16[5] * y + M16[9] * z + M16[13];
                float qz = M16[2] * x + M16[6] * y + M16[10] * z + M16[14];
                float ty = (float) (ROT[0] * qx + ROT[1] * qy + ROT[2] * qz) + pivotY;
                if (ty > best) best = ty;
            }
        }
        return best;
    }

    /**
     * Px to lower the figure: {@code reference} minus the lowest of the grounded legs. A leg that does not count (a free
     * foot) is passed as NaN; both NaN gives 0.
     */
    public static float offset(float reference, float lowestRight, float lowestLeft) {
        float low = Float.isNaN(lowestRight) ? lowestLeft : Float.isNaN(lowestLeft) ? lowestRight : Math.max(lowestRight, lowestLeft);
        return Float.isNaN(low) ? 0F : reference - low;
    }
}
