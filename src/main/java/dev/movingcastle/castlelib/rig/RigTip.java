package dev.movingcastle.castlelib.rig;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Rig lq-197 part 3: the implement's tip as pure maths (JOML only), kept apart from the client classes so it can be tested.
 * <ul>
 *   <li>{@link #drawnTip}: the tip of a wand drawn in a hand frame: {@code frame * display * (0, -tipY, 0)}. The host draws
 *   its wand turned half round x, so its tip (0, tipY, 0) is (0, -tipY, 0) in the display frame (the same convention as
 *   {@link RigAim}'s axis).</li>
 *   <li>{@link #firstPersonOffset}: the documented first person estimate, an offset from the camera.</li>
 * </ul>
 * Render thread / one thread at a time.
 */
public final class RigTip {
    /** First person estimate, blocks from the camera along its look. PROVISIONAL(lq-197-first-person-tip): tune with the first person look. */
    public static final float FP_FORWARD = 0.9F;
    /** First person estimate, blocks towards the wand's side of the view. PROVISIONAL(lq-197-first-person-tip) */
    public static final float FP_SIDE = 0.28F;
    /** First person estimate, blocks below the camera's up. PROVISIONAL(lq-197-first-person-tip) */
    public static final float FP_DOWN = 0.22F;

    private static final Matrix4f SCRATCH = new Matrix4f();

    private RigTip() {
    }

    /** @param frame the hand frame the item is drawn in (not changed); @param display the item's display transform (not changed); @return {@code out} */
    public static Vector3f drawnTip(Matrix4f frame, Matrix4f display, float tipY, Vector3f out) {
        SCRATCH.set(frame).mul(display);
        return SCRATCH.transformPosition(out.set(0.0F, -tipY, 0.0F));
    }

    /**
     * Offset from the camera of the estimated tip: {@code look*FP_FORWARD + right*(+-FP_SIDE) - up*FP_DOWN}.
     * @param left the camera's left vector (right is its negation); @param rightSide true when the wand is on the right of the view
     */
    public static Vector3f firstPersonOffset(Vector3f look, Vector3f left, Vector3f up, boolean rightSide, Vector3f out) {
        float side = rightSide ? -FP_SIDE : FP_SIDE; // along the left vector
        return out.set(look).mul(FP_FORWARD).fma(side, left).fma(-FP_DOWN, up);
    }
}
