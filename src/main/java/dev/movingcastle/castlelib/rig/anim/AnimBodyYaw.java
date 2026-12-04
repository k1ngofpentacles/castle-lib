package dev.movingcastle.castlelib.rig.anim;

import net.minecraft.util.Mth;

/**
 * Animation batch 1 needs, item 3: the drawn body turn of a clip with {@code "body_yaw": "look"}, pure so a headless test can
 * prove it. The caller (client {@code AnimPlayer}) adds the result to {@code RigPoses}' body-yaw accumulator; the server and
 * {@code yBodyRot} are never touched.
 */
public final class AnimBodyYaw {
    private AnimBodyYaw() {
    }

    /**
     * Degrees to add to the drawn body yaw: {@code weight x wrapDegrees(headYaw - bodyYaw)}, the two yaws interpolated at the
     * partial tick as {@code LivingEntityRenderer} reads them. 0 for a clip without the field, in the first-person pass, or at
     * weight 0.
     */
    public static float delta(AnimClipDef def, double trunkWeight, boolean firstPerson, float headYaw, float bodyYaw) {
        if (!def.bodyYawLook() || firstPerson || trunkWeight <= 0) return 0F;
        return (float) (trunkWeight * Mth.wrapDegrees(headYaw - bodyYaw));
    }
}
