package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.client.anim.AnimClientConfig;
import dev.movingcastle.castlelib.rig.RigEye;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;

/**
 * lq-440 part A, PROVISIONAL(eye-on-the-neck): the first-person camera moves with {@link RigEye} (the eye on arcs about the neck). Called at the
 * end of {@code Camera.setup} ({@code CameraEyeMixin}), after vanilla's eye-height lerp, first person only. Idle cost: one volatile read.
 * Client thread only (one scratch array).
 */
public final class RigEyeCamera {
    private static final float[] OFF = new float[3];

    private RigEyeCamera() {
    }

    /** True when this entity's view takes the eye offset: the local player, standing or crouching (the body upright under the head). */
    public static boolean applies(Entity entity) {
        if (!AnimClientConfig.eyeOnNeck()) return false;
        if (!(entity instanceof LivingEntity living) || entity != Minecraft.getInstance().player) return false;
        if (living.isSleeping() || living.isFallFlying() || living.isVisuallySwimming() || living.isAutoSpinAttack()) return false;
        Pose pose = living.getPose();
        return pose == Pose.STANDING || pose == Pose.CROUCHING;
    }

    /** The head's yaw relative to the body, degrees, partial-tick lerped (the third-person model's netHeadYaw). */
    public static float yawRel(LivingEntity e, float partial) {
        return Mth.wrapDegrees(Mth.rotLerp(partial, e.yHeadRotO, e.yHeadRot) - Mth.rotLerp(partial, e.yBodyRotO, e.yBodyRot));
    }

    /** The world-space eye offset of {@code entity}'s look into {@code d} (3: x, y, z, blocks). Call only when {@link #applies}. */
    public static void worldOffset(Entity entity, float partial, double[] d) {
        LivingEntity living = (LivingEntity) entity;
        worldOffset(entity.getViewXRot(partial), yawRel(living, partial), Mth.rotLerp(partial, living.yBodyRotO, living.yBodyRot), d);
    }

    /**
     * lq-440 part D: {@link #worldOffset(Entity, float, double[])} on plain numbers (head pitch, head-minus-body yaw, body yaw, degrees), so the
     * own-body draw's test reaches the one function the camera mixin uses.
     */
    public static void worldOffset(float pitchDeg, float yawRelDeg, float bodyYawDeg, double[] d) {
        RigEye.offset(pitchDeg, yawRelDeg, OFF);
        d[0] = RigEye.worldX(OFF, bodyYawDeg);
        d[1] = OFF[1];
        d[2] = RigEye.worldZ(OFF, bodyYawDeg);
    }
}
