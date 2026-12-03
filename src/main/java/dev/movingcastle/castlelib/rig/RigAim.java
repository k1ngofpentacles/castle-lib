package dev.movingcastle.castlelib.rig;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Rig lq-197 part 2: the aim turn as pure maths (JOML only). Given the frame a held item is about to be drawn in
 * (rotation, local to world), the item's long axis in that frame and a look direction in world space, {@link #turn}
 * returns the smallest rotation, applied about the grip in the local frame, that puts the axis on the look direction:
 * {@code frame * turn * axis = look}.
 *
 * <p>Render thread / one thread at a time: it keeps one scratch vector.
 */
public final class RigAim {
    private static final Vector3f LOCAL = new Vector3f();

    private RigAim() {
    }

    /**
     * @param frame     rotation of the local frame (local to world), not changed
     * @param axisLocal unit long axis of the item, in the local frame
     * @param look      look direction in world space (any length but zero)
     * @param out       receives the turn; identity when {@code look} is zero
     * @return {@code out}
     */
    public static Quaternionf turn(Quaternionf frame, Vector3f axisLocal, Vector3f look, Quaternionf out) {
        if (look.lengthSquared() < 1.0E-12F) return out.identity();
        LOCAL.set(look).normalize();
        frame.transformInverse(LOCAL); // the look in the local frame
        return out.rotationTo(axisLocal.x, axisLocal.y, axisLocal.z, LOCAL.x, LOCAL.y, LOCAL.z);
    }
}
