package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.client.anim.AnimClientConfig;
import dev.movingcastle.castlelib.rig.RigEye;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;

/**
 * lq-440 part A, PROVISIONAL(eye-on-the-neck): the third-person head bows on the same two hinges as the first-person eye
 * ({@link RigEye}). Players only. Vanilla keeps the head part's rotation ({@code xRot = pitch}, {@code yRot = yaw}); this moves the part's
 * origin by {@link RigEye#headOriginPx}, so the head is the rigid body the chain moves and its eye lands where {@link RigEye#offset} puts it. The
 * hat layer (copied from the head by vanilla before this runs) is copied again; nothing else moves. Standing and crouching only, like the
 * camera. Idle cost: one volatile read.
 */
public final class RigEyeHead {
    private static final float[] T = new float[3];

    private RigEyeHead() {
    }

    /** Called at RETURN of {@code PlayerModel.setupAnim} (client thread, one scratch array). */
    public static void bow(PlayerModel<?> model, LivingEntity entity, float netHeadYaw, float headPitch) {
        if (!(entity instanceof Player)) return;
        Pose pose = entity.getPose();
        if (!bowOn(entity) || entity.isSleeping() || entity.isFallFlying() || entity.isVisuallySwimming() || entity.isAutoSpinAttack()
                || (pose != Pose.STANDING && pose != Pose.CROUCHING)) {
            // vanilla never resets head x and z, so take back what this wrote last (and only that)
            if (model.head.x == lastX && model.head.z == lastZ && (lastX != 0F || lastZ != 0F)) {
                model.head.x = 0F;
                model.head.z = 0F;
                model.hat.copyFrom(model.head);
            }
            lastX = 0F;
            lastZ = 0F;
            return;
        }
        // lq-440 E, PROVISIONAL(look-down-lean): the neck stops at 60 on a body that leans (RigLookLean then turns the head and leans the upper body)
        RigEye.headOriginPx(RigEye.leans((Player) entity) ? RigEye.neckFor(headPitch) : headPitch, netHeadYaw, T);
        model.head.x = T[0];
        model.head.z = T[2];
        model.head.y += T[1]; // vanilla sets head.y every call (0, or 4.2 crouching)
        lastX = T[0];
        lastZ = T[2];
        model.hat.copyFrom(model.head);
    }

    private static float lastX, lastZ;

    /**
     * Part 2b item 6: the c80 force (the own body drawn from the face) applies to the LOCAL player's own view only; every other entity's head bow, and the
     * local player's own in third person, follows the user's {@code eye_on_neck} option as before.
     */
    private static boolean bowOn(LivingEntity entity) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        boolean ownFirstPerson = entity == mc.player && mc.options.getCameraType().isFirstPerson();
        return RigEye.headBowOn(ownFirstPerson, AnimClientConfig.eyeOnNeck(), AnimClientConfig.eyeOnNeckEffective());
    }
}
