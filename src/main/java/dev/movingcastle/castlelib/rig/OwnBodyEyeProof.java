package dev.movingcastle.castlelib.rig;

import org.joml.Vector3f;

/**
 * The numbers behind DECIDED(eye-halfway-back) (USER 2026-12-11: "make sure we're not going to be looking at the inside of the player model's head"): the
 * eye point lies INSIDE the head's cubes, so the own view is safe only because nothing of the head is drawn into it. This class holds the geometry the
 * pack test checks; the paths that keep the head out are in code ({@code OwnBodyDraw.hideParts}: head and hat parts hidden; {@code layerShown}: an
 * allow-list that leaves out {@code CustomHeadLayer} and every head-following layer; {@code HumanoidArmorLayerOwnBodyMixin}: the head armour slot;
 * {@code CuriosLayerOwnBodyMixin}: the head slots of Curios). Pure maths in model px (x to the player's left, y down, z back, the neck pivot at the origin).
 */
public final class OwnBodyEyeProof {
    /** Vanilla's near clip plane, blocks ({@code GameRenderer.PROJECTION_Z_NEAR}). */
    public static final double NEAR_BLOCKS = 0.05;
    /** The head cube, px: half width and depth 4, from 8 above the pivot to the pivot. The hat layer is the same cube grown by 0.5. */
    public static final float HEAD_HALF = 4F, HAT_HALF = 4.5F, HEAD_TOP = -8F, HAT_TOP = -8.5F, HAT_BOTTOM = 0.5F;
    /** The jacket (the torso's second layer) is the 8 x 12 x 4 body cube grown by 0.25: its front face is at z = -2.25, x +-4.25, y from -0.25 to 12.25. */
    public static final float JACKET_FRONT_Z = -2.25F, JACKET_HALF_X = 4.25F, JACKET_TOP_Y = -0.25F, JACKET_BOTTOM_Y = 12.25F;

    private static final Vector3f P = new Vector3f();

    private OwnBodyEyeProof() {
    }

    /** The near plane's reach in model px (the figure is drawn at {@link RigEye#FIGURE_SCALE}). */
    public static double nearPx() {
        return NEAR_BLOCKS / (RigEye.FIGURE_SCALE / 16.0);
    }

    /**
     * How far inside the hat cube (the larger of the head's two cubes) the eye point lies, px: the least distance to one of its six faces, in the head
     * part's own frame, where the eye is the same point at every pitch and head offset ({@code (0, -EYE_UP_PX, -EYE_FORWARD_PX)}). Positive = inside.
     */
    public static double marginInsideHat() {
        double x = 0, y = -RigEye.EYE_UP_PX, z = -RigHeadEye.EYE_FORWARD_PX;
        double m = HAT_HALF - Math.abs(x);
        m = Math.min(m, HAT_HALF - Math.abs(z));
        m = Math.min(m, y - HAT_TOP);
        m = Math.min(m, HAT_BOTTOM - y);
        return m;
    }

    /**
     * The eye point of a head part pitched {@code pitchDeg} down about its pivot (a head offset adds its own angles to this), pulled back {@code pullPx}
     * along the head's forward axis (a wall pull-back moves the eye toward the axis along the look; with the head on the look that is the forward axis),
     * in model px, into {@code out}. The pull never goes past the axis ({@link RigHeadEye#EYE_FORWARD_PX}).
     */
    public static Vector3f eyeAt(double pitchDeg, double pullPx, Vector3f out) {
        double pull = Math.max(0.0, Math.min(pullPx, RigHeadEye.EYE_FORWARD_PX));
        RigHeadEye.partEye(0, 0, 0, (float) Math.toRadians(pitchDeg), 0, 0, P); // blocks, model frame
        // the pull moves the eye back along the head's forward axis, which the pitch turned like the point itself: forward = (0, sin a, -cos a), the pull is minus that
        double a = Math.toRadians(pitchDeg);
        out.set(P.x * 16F, (float) (P.y * 16F - pull * Math.sin(a)), (float) (P.z * 16F + pull * Math.cos(a)));
        return out;
    }

    /**
     * The distance, px, from the eye point at {@code pitchDeg} (and {@code pullPx} pulled back) to the jacket's front face rectangle, the nearest drawn part
     * of the own body to the head's region (the torso keeps its front face only; the shoulders recess into the torso). The lean of a steep look down turns
     * the chest as well and is NOT in this number: it is the harness's still.
     */
    public static double distanceToJacketFront(double pitchDeg, double pullPx) {
        Vector3f e = eyeAt(pitchDeg, pullPx, new Vector3f());
        double dx = Math.max(0.0, Math.abs(e.x) - JACKET_HALF_X);
        double dy = Math.max(JACKET_TOP_Y - e.y, Math.max(0.0, e.y - JACKET_BOTTOM_Y));
        double dz = Math.abs(e.z - JACKET_FRONT_Z);
        // an eye behind the face plane (z > front) inside the footprint is "inside the torso": its distance to the face is still dz
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
