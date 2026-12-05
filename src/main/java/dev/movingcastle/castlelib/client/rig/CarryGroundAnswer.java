package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.CarryGroundMath;

/**
 * Owned by the look judge (USER decisions.md:934): the arm and wrist answer to the ground probe. Stub until then.
 */
public final class CarryGroundAnswer {
    private CarryGroundAnswer() {
    }

    /**
     * Called after the carry pose's rows are written, only when the probe asks for something ({@code req} is not {@link CarryGroundMath.Request#NONE}).
     * {@code req.liftPx()} raises (positive) or lowers the butt along the body's up axis; {@code req.tiltDeg()} swings it toward the feet about the grip.
     */
    public static void apply(CarryGroundMath.Request req, RigChannels out, boolean leftArm) {
    }
}
