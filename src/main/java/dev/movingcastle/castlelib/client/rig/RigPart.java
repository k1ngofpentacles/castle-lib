package dev.movingcastle.castlelib.client.rig;

/**
 * Rig P1: hinge state on a {@code ModelPart} (added by {@code ModelPartRigMixin}). Three floats per hinge, root-out:
 * bend_x, bend_z, twist (radians, channel values: the left-side mirror already applied). Null until first set.
 * HEAD of {@code HumanoidModel.setupAnim} clears the chained parts, so a pose sets them each frame; a {@link RigCube}
 * reads its part's hinges when it draws.
 */
public interface RigPart {
    /** The hinge array ({@code RigHingeTable.MAX_HINGES * 3}), or null when never set. Do not keep it. */
    float[] castlelib$hinges();

    void castlelib$setHinge(int hinge, float bendX, float bendZ, float twist);

    /** Zeroes the hinges (no allocation; a part never set stays null). */
    void castlelib$clearHinges();

    /** Takes {@code from}'s hinges (an overlay following its limb). */
    void castlelib$copyHinges(RigPart from);
}
