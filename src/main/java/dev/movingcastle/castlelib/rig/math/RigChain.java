package dev.movingcastle.castlelib.rig.math;

/**
 * One model cube cut by an ordered chain of hinge planes (rig T0). Pure data: JOML and java.* only, so the offline
 * pose-check can load it beside the mod's other pose classes.
 *
 * <p>Positions are in the part's model space, in pixels, y growing downward as in vanilla. Every hinge is a plane of
 * constant y ({@code hinges[i]}, pixels from the part pivot), listed from the root out: the arm's elbow (y 4.2) then its
 * wrist (y 7.5), leaving the hand 2.5 px (joints.json, review F4); the leg's knee; the waist. The segment beyond the last hinge is the far end: for arms and legs that is the
 * lower end ({@code farIsMaxY = true}); for the waist the upper end ({@code farIsMaxY = false}), so head and arms ride on
 * it. Segment 0 is the root segment, segment {@code hingeCount()} the far end.
 *
 * <p>Each hinge turns about the line through ({@code centreX}, hinge y, {@code centreZ}): bends about a horizontal axis,
 * twists about the vertical (long) axis.
 */
public final class RigChain {
    /** One hinge (elbow, knee, waist) or two (elbow and wrist) on the humanoid; up to six on a skeleton bone. */
    public static final int MAX_HINGES = 6;

    public final float minX, minY, minZ, maxX, maxY, maxZ;
    public final float centreX, centreZ;
    public final boolean farIsMaxY;
    private final float[] hinges;
    /**
     * Twist chain B: shares of one whole-back value (twist, bend_x, bend_z, each {@code hingeCount()} long) or null. A chain
     * with shares is a spread chain: callers hand the maths ONE triple (bend_x, bend_z, twist) in the first three floats of
     * the params and {@link RigMath} spreads it over the hinges ({@link #expand}); without shares params are one triple per hinge.
     */
    private final float[] shareTwist, shareX, shareZ;
    /**
     * Seam flags per hinge, or null (none). A seam hinge (the wrist) cuts the part into separate rigid pieces; its twist
     * turns the far piece AFTER its bend ({@link RigMath}). A spread chain has none.
     */
    private final boolean[] seams;
    /** The limb narrowing (0.8.11, lq-310), or null (none). See {@link RigTaper}. */
    private final RigTaper taper;

    private RigChain(float minX, float minY, float minZ, float maxX, float maxY, float maxZ, boolean farIsMaxY, float[] hinges) {
        this(minX, minY, minZ, maxX, maxY, maxZ, farIsMaxY, hinges, null, null, null, null, null);
    }

    private RigChain(float minX, float minY, float minZ, float maxX, float maxY, float maxZ, boolean farIsMaxY, float[] hinges,
                     float[] shareTwist, float[] shareX, float[] shareZ, boolean[] seams, RigTaper taper) {
        this.seams = seams;
        this.taper = taper;
        this.shareTwist = shareTwist;
        this.shareX = shareX;
        this.shareZ = shareZ;
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
        this.centreX = (minX + maxX) / 2F;
        this.centreZ = (minZ + maxZ) / 2F;
        this.farIsMaxY = farIsMaxY;
        this.hinges = hinges;
    }

    /**
     * @param hinges hinge y values from the root out: strictly inside (minY, maxY), and moving toward the far end
     *               (increasing when {@code farIsMaxY}, decreasing otherwise)
     */
    public static RigChain of(float minX, float minY, float minZ, float maxX, float maxY, float maxZ, boolean farIsMaxY,
                              float... hinges) {
        if (!(minX < maxX && minY < maxY && minZ < maxZ)) throw new IllegalArgumentException("empty box");
        if (hinges == null || hinges.length < 1 || hinges.length > MAX_HINGES)
            throw new IllegalArgumentException("a chain holds 1 to " + MAX_HINGES + " hinges");
        float last = farIsMaxY ? minY : maxY;
        for (int k = 0; k < hinges.length; k++) {
            float h = hinges[k];
            if (!(h > minY && h < maxY)) throw new IllegalArgumentException("hinge y " + h + " outside the box");
            // a hinge at the same height as the one before it (the hand's grip turn, hand-grip-axis) turns about the same point
            boolean bound = k > 0 && h == last;
            if (!bound && (farIsMaxY ? h <= last : h >= last)) throw new IllegalArgumentException("hinges must run from the root out");
            last = h;
        }
        return new RigChain(minX, minY, minZ, maxX, maxY, maxZ, farIsMaxY, hinges.clone());
    }

    /**
     * A spread chain (twist chain B, the back): the hinges as {@link #of}, plus the shares of one whole value each hinge
     * takes (each array as long as {@code hinges}, each summing to 1 within 1e-4).
     */
    public static RigChain ofSpread(float minX, float minY, float minZ, float maxX, float maxY, float maxZ, boolean farIsMaxY,
                                    float[] hinges, float[] twist, float[] bendX, float[] bendZ) {
        RigChain base = of(minX, minY, minZ, maxX, maxY, maxZ, farIsMaxY, hinges);
        for (float[] s : new float[][] {twist, bendX, bendZ}) {
            if (s == null || s.length != hinges.length) throw new IllegalArgumentException("a share list needs one value per hinge");
            float sum = 0F;
            for (float v : s) sum += v;
            if (Math.abs(sum - 1F) > 1.0E-4F) throw new IllegalArgumentException("the shares of a spread must sum to 1, not " + sum);
        }
        return new RigChain(minX, minY, minZ, maxX, maxY, maxZ, farIsMaxY, base.hinges, twist.clone(), bendX.clone(), bendZ.clone(), null, null);
    }

    /**
     * {@link #of} with seam flags, one per hinge (a true flag makes that hinge a seam: the part is cut there into rigid
     * pieces, see {@link RigMath}). All false gives the same chain as {@link #of}.
     */
    public static RigChain ofSeams(float minX, float minY, float minZ, float maxX, float maxY, float maxZ, boolean farIsMaxY,
                                   float[] hinges, boolean[] seams) {
        RigChain base = of(minX, minY, minZ, maxX, maxY, maxZ, farIsMaxY, hinges);
        if (seams == null || seams.length != hinges.length) throw new IllegalArgumentException("a seam list needs one flag per hinge");
        boolean any = false;
        for (boolean b : seams) any |= b;
        return any ? new RigChain(minX, minY, minZ, maxX, maxY, maxZ, farIsMaxY, base.hinges, null, null, null, seams.clone(), null) : base;
    }

    /** A copy of this chain with the limb narrowing {@code taper} (null = none); the cube, hinges, seams and shares are shared. */
    public RigChain withTaper(RigTaper taper) {
        RigChain c = new RigChain(minX, minY, minZ, maxX, maxY, maxZ, farIsMaxY, hinges, shareTwist, shareX, shareZ, seams, taper);
        c.blended = blended;
        return c;
    }

    /** Hinges whose seam is blended by a zone (hand-grip-axis: the wrist); null = none. A blended seam keeps its turn order but is not cut. */
    private boolean[] blended;

    /** A copy of this chain whose seam hinges flagged in {@code blended} are not cut (they keep the seam's turn order). */
    public RigChain withBlended(boolean[] blended) {
        RigChain c = new RigChain(minX, minY, minZ, maxX, maxY, maxZ, farIsMaxY, hinges, shareTwist, shareX, shareZ, seams, taper);
        boolean any = false;
        for (boolean b : blended) any |= b;
        c.blended = any ? blended.clone() : null;
        return c;
    }

    /** True when hinge {@code i} cuts the part into separate rigid pieces: a seam that no zone blends. */
    public boolean cut(int i) {
        return seam(i) && (blended == null || !blended[i]);
    }

    /** The limb narrowing of this chain's cube, or null (full width everywhere). */
    public RigTaper taper() {
        return taper;
    }

    /** True when hinge {@code i} is a seam (the part is cut there into separate rigid pieces). */
    public boolean seam(int i) {
        return seams != null && seams[i];
    }

    public boolean anySeam() {
        return seams != null;
    }

    public boolean spread() {
        return shareTwist != null;
    }

    /** The share of the whole twist (or bend_x, bend_z) hinge {@code i} takes; chain must be {@link #spread()}. */
    public float shareTwist(int i) {
        return shareTwist[i];
    }

    public float shareBendX(int i) {
        return shareX[i];
    }

    public float shareBendZ(int i) {
        return shareZ[i];
    }

    private static final ThreadLocal<float[]> BEND_X_OVERRIDE = new ThreadLocal<>();

    /**
     * Canon T4 part A: the bend_x shares {@link #expand} uses on this thread for a chain of the same hinge count, or null for the table's own. A clip whose
     * Blender source used another spine split (the look-down lean) sets it for the draw of the one entity it poses and clears it at the end of that draw;
     * the table's 5:4:3 stays the default for every other pose. Render thread only.
     */
    public static void setBendXOverride(float[] shares) {
        if (shares == null && BEND_X_OVERRIDE.get() == null) return;
        BEND_X_OVERRIDE.set(shares);
    }

    /**
     * Spreads one whole value {@code whole = {bendX, bendZ, twist}} (the first three floats) over the hinges into
     * {@code out} (three per hinge, root out). A chain with no shares copies {@code hingeCount() * 3} floats.
     */
    public void expand(float[] whole, float[] out) {
        int n = hinges.length;
        if (shareTwist == null) {
            System.arraycopy(whole, 0, out, 0, n * 3);
            return;
        }
        float bx = whole[0], bz = whole[1], tw = whole[2];
        float[] sx = shareX, ov = BEND_X_OVERRIDE.get();
        if (ov != null && ov.length == n) sx = ov; // canon T4 part A: the look-down lean's own spine split (a per-clip parameter)
        for (int i = 0; i < n; i++) {
            out[3 * i] = bx * sx[i];
            out[3 * i + 1] = bz * shareZ[i];
            out[3 * i + 2] = tw * shareTwist[i];
        }
    }

    /**
     * A chain from a skeleton bone: {@code far} end and the {@code at_px} list (px from the part pivot along Y,
     * root-out). The same checks as {@link #of}: every hinge strictly inside the cube, in order toward the far end.
     */
    public static RigChain of(float minX, float minY, float minZ, float maxX, float maxY, float maxZ,
                              dev.movingcastle.castlelib.rig.RigSkeleton.Bone bone) {
        return of(minX, minY, minZ, maxX, maxY, maxZ, bone.farIsMaxY(), bone.atPx());
    }

    public int hingeCount() {
        return hinges.length;
    }

    public float hingeY(int i) {
        return hinges[i];
    }

    /**
     * True when hinge {@code i} sits at the same height as hinge {@code i - 1} and turns about the same point (the hand's grip
     * turn after the wrist, hand-grip-axis): no plane, ring or zone of its own; its transform follows the hinge before it.
     */
    public boolean bound(int i) {
        return i > 0 && hinges[i] == hinges[i - 1];
    }

    /** Signed distance past hinge {@code i} toward the far end (positive = beyond the plane). */
    float past(int i, float y) {
        return farIsMaxY ? y - hinges[i] : hinges[i] - y;
    }
}
