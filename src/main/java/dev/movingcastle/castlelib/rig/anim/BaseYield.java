package dev.movingcastle.castlelib.rig.anim;

/**
 * PROVISIONAL(idle-base-yields-aiming-arm): the fade of a base clip's ARM rows on an arm that vanilla poses absolutely (a bow, a crossbow, a spyglass, a thrown
 * spear, a block, a horn, a brush, any modded pose, or the use of an item with that arm's hand). The yield weight goes 0 to 1 over the idle's own arm blend (the
 * clip's blend out, at least the arm floor) and back 1 to 0 over its blend in, linear in time. Pure (loads on any side).
 */
public final class BaseYield {
    private BaseYield() {
    }

    /**
     * The yield weight after {@code dt} ticks: {@code cur} moves toward 1 when {@code yielding}, else toward 0, at 1 / {@code ticksIn} per tick (rising: the idle's
     * arm blend out) or 1 / {@code ticksOut} per tick (falling: its blend in). A blend length of 0 or less jumps. {@code dt} below 0 counts as 0. Result in 0..1.
     */
    public static double fade(double cur, boolean yielding, double dt, double ticksRise, double ticksFall) {
        double c = Math.max(0.0, Math.min(1.0, cur));
        if (dt <= 0) return c;
        if (yielding) return ticksRise <= 0 ? 1.0 : Math.min(1.0, c + dt / ticksRise);
        return ticksFall <= 0 ? 0.0 : Math.max(0.0, c - dt / ticksFall);
    }

    /**
     * True when vanilla poses the arm absolutely: its arm pose is not a rest pose ({@code rest}: EMPTY or ITEM) or the entity uses an item with that arm's hand.
     * Pure; the punch swing is not a reason.
     */
    public static boolean yields(boolean restPose, boolean usingWithThisArm) {
        return !restPose || usingWithThisArm;
    }

    /**
     * As {@link #yields(boolean, boolean)}, and also when the OTHER arm's pose is two-handed ({@code otherTwoHanded}: vanilla's
     * {@code HumanoidModel.ArmPose.isTwoHanded()}, a bow, a crossbow charge or hold, any modded two-handed pose): vanilla poses both arms from the one pose, the
     * bracing arm included (round 2, R1). Pure.
     */
    public static boolean yields(boolean restPose, boolean usingWithThisArm, boolean otherTwoHanded) {
        return yields(restPose, usingWithThisArm) || otherTwoHanded;
    }

    /**
     * As the three-argument form, and also when our own carry writer posed this arm this frame ({@code carried}): a carry pose is an absolute pose, so the idle's arm
     * rows fade out of it exactly as out of an arm vanilla poses, in both views (round 2, R4). Pure.
     */
    public static boolean yields(boolean restPose, boolean usingWithThisArm, boolean otherTwoHanded, boolean carried) {
        return yields(restPose, usingWithThisArm, otherTwoHanded) || carried;
    }
}
