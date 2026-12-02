package dev.movingcastle.castlelib.rig.math;

/**
 * One model cube cut by an ordered chain of hinge planes (rig T0). Pure data: JOML and java.* only, so the offline
 * pose-check can load it beside the mod's other pose classes.
 *
 * <p>Positions are in the part's model space, in pixels, y growing downward as in vanilla. Every hinge is a plane of
 * constant y ({@code hinges[i]}, pixels from the part pivot), listed from the root out: the arm's elbow (y 3) then its
 * wrist (y 7), splitting the vanilla arm (y -2..10) 5 : 4 : 3 (user, card R2a); the leg's knee; the waist. The segment beyond the last hinge is the far end: for arms and legs that is the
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

    private RigChain(float minX, float minY, float minZ, float maxX, float maxY, float maxZ, boolean farIsMaxY, float[] hinges) {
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
        for (float h : hinges) {
            if (!(h > minY && h < maxY)) throw new IllegalArgumentException("hinge y " + h + " outside the box");
            if (farIsMaxY ? h <= last : h >= last) throw new IllegalArgumentException("hinges must run from the root out");
            last = h;
        }
        return new RigChain(minX, minY, minZ, maxX, maxY, maxZ, farIsMaxY, hinges.clone());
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

    /** Signed distance past hinge {@code i} toward the far end (positive = beyond the plane). */
    float past(int i, float y) {
        return farIsMaxY ? y - hinges[i] : hinges[i] - y;
    }
}
