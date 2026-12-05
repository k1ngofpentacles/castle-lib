package dev.movingcastle.castlelib.client.rig;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.movingcastle.castlelib.rig.RigEye;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * lq-440 E, PROVISIONAL(look-down-lean) (USER docs/showcase/decisions.md:919-920, :932): on a steep look down a player's body leans over, and
 * everyone nearby sees it. The neck stops at 60; the eyes take the next {@link RigEye#EYE_SHARE_DEG} degrees; the rest of the look is the trunk
 * flexing forward at the hips, up to {@link RigEye#LEAN_MAX_DEG} ({@link RigEye#leanDeg}, the same number the eye uses, so the own view and the
 * pose agree).
 *
 * <p>The figure is also set back by {@link RigEye#leanShiftPx}, so the head stays over the feet and the hips go back, as in the game's own
 * crouch (USER 2026-12-05: crouching is a lean too, and the two must flow into one another).
 *
 * <p>How it is posed: the lean is a rotation of the whole figure on the render stack, about the hip line (model space: y 12 px, z 0), so the body
 * cube, the head, the arms, every layer, the held item and every Castle Lib hinge mesh lean together with no part left behind. The parts that do
 * not lean are then turned back in the part's own angles:
 * <ul>
 * <li>the legs, by the whole hip angle, so they stay planted (their pivots lie on the hip line); they tilt back about the ankle line by
 * {@link RigEye#LEG_BACK_SHARE} of the lean (hips back as the trunk goes forward);</li>
 * <li>the head is not turned back: it holds 60 to the trunk and goes down with it (60 plus the lean to the world);</li>
 * <li>each arm, by the lean, in {@link #arms} after the carry poses are written: a free arm keeps hanging and a carried item keeps its place
 * in the world.</li>
 * </ul>
 * {@link #apply} is called at the head of {@code RigPose.afterSetupAnimBody}, {@link #arms} right after its carry poses; the look solve and
 * the seats then work in the trunk's frame as they do upright. Idle cost: one compare ({@link RigEye#leanFor}) per drawn player. Client thread only.
 */
public final class RigLookLean {
    private static final double[] R = new double[9], RX = new double[9], OUT = new double[9];
    private static final float[] E = new float[3];
    /** The lean {@link #apply} set for the model now being posed, radians; {@link #arms} takes it. */
    private static double pending;

    private RigLookLean() {
    }

    /** Leans {@code model} for {@code entity} on {@code stack} (model space, after the renderer's flip and drop). */
    public static void apply(HumanoidModel<?> model, LivingEntity entity, float partial, PoseStack stack) {
        pending = 0.0;
        if (!(entity instanceof Player player) || !(model instanceof PlayerModel<?>) || !RigEye.leans(player)) return;
        // USER :920: the neck stops at 60 to the trunk, lean or no lean (the eyes and then the body take the rest)
        float stop = (float) Math.toRadians(RigEye.NECK_STOP_DEG);
        if (model.head.xRot > stop) {
            model.head.xRot = stop;
            model.hat.copyFrom(model.head);
        }
        float lean = stack != null ? RigEye.leanDeg(player, partial) : 0F;
        if (lean <= 0F) return;
        double l = Math.toRadians(lean), back = l * RigEye.LEG_BACK_SHARE;
        float hip = RigEye.HIP_BELOW_NECK_PX / 16F, ankle = RigEye.ANKLE_BELOW_NECK_PX / 16F;
        // model space is y down, z back: +x rotation carries what is above a pivot forward
        stack.translate(0F, 0F, RigEye.leanShiftPx(lean) / 16F); // set back: the head stays over the feet, as in the game's crouch
        stack.translate(0F, ankle, 0F);
        stack.mulPose(Axis.XP.rotation((float) -back));
        stack.translate(0F, hip - ankle, 0F);
        stack.mulPose(Axis.XP.rotation((float) (l + back)));
        stack.translate(0F, -hip, 0F);
        turn(model.rightLeg, -(l + back));
        turn(model.leftLeg, -(l + back));
        pending = l;
        PlayerModel<?> pm = (PlayerModel<?>) model;
        pm.rightPants.copyFrom(model.rightLeg);
        pm.leftPants.copyFrom(model.leftLeg);
    }

    /**
     * The arms under a lean: each is turned back by the lean about its shoulder, so a free arm keeps hanging and a carried item keeps its
     * place in the world (a pole stays upright with its butt on the ground), as in the game's crouch, where the trunk tilts and the arms do
     * not follow it. Called after the carry and blocking poses are written. The shoulders themselves go with the trunk.
     */
    public static void arms(HumanoidModel<?> model) {
        double l = pending;
        pending = 0.0;
        if (l == 0.0) return;
        turn(model.rightArm, -l);
        turn(model.leftArm, -l);
        if (model instanceof PlayerModel<?> pm) {
            pm.rightSleeve.copyFrom(model.rightArm);
            pm.leftSleeve.copyFrom(model.leftArm);
        }
    }

    /** The part's rotation with a turn of {@code rad} about the model's x axis put in front of it: {@code Rx(rad) (Rz Ry Rx)}, written back as the part's angles. */
    private static void turn(ModelPart p, double rad) {
        RigWaistFollow.toMatrix(p.xRot, p.yRot, p.zRot, R);
        double c = Math.cos(rad), s = Math.sin(rad);
        RX[0] = 1; RX[1] = 0; RX[2] = 0;
        RX[3] = 0; RX[4] = c; RX[5] = -s;
        RX[6] = 0; RX[7] = s; RX[8] = c;
        for (int r = 0; r < 3; r++) {
            for (int k = 0; k < 3; k++) {
                OUT[r * 3 + k] = RX[r * 3] * R[k] + RX[r * 3 + 1] * R[3 + k] + RX[r * 3 + 2] * R[6 + k];
            }
        }
        RigWaistFollow.toEuler(OUT, p.xRot + rad, p.yRot, p.zRot, E);
        p.xRot = E[0];
        p.yRot = E[1];
        p.zRot = E[2];
    }
}
