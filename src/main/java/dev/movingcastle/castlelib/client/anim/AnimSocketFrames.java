package dev.movingcastle.castlelib.client.anim;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.api.anim.AnimSocket;
import dev.movingcastle.castlelib.client.rig.RigPose;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Matrix4f;

/**
 * The client half of {@code Anim.socket}: kept out of {@code Anim} so that class stays loadable on a dedicated server
 * (a client class in one of its static fields would be loaded with it). Render thread only (scratch state).
 */
public final class AnimSocketFrames {
    private static final Matrix4f SEGMENT = new Matrix4f();
    private static final PoseStack ARM_STACK = new PoseStack();

    private AnimSocketFrames() {
    }

    /** See {@code Anim.socket}. */
    public static boolean socket(HumanoidModel<?> model, LivingEntity entity, AnimSocket socket, Matrix4f out) {
        HumanoidArm main = entity.getMainArm();
        HumanoidArm off = main.getOpposite();
        return switch (socket) {
            case HAND_MAIN -> armSocket(model, main, true, out);
            case HAND_OFF -> armSocket(model, off, true, out);
            case FOREARM_MAIN -> armSocket(model, main, false, out);
            case FOREARM_OFF -> armSocket(model, off, false, out);
            case HEAD -> {
                partFrame(model.head, out);
                yield true;
            }
            case CHEST, BACK, HIP_MAIN, HIP_OFF -> false;
        };
    }

    /**
     * The arm's frame as the model's own {@code translateToHand} gives it (so a slim player arm's half-pixel shift and any
     * override are kept) times its bent hand or forearm segment (identity when straight).
     */
    private static boolean armSocket(HumanoidModel<?> model, HumanoidArm arm, boolean hand, Matrix4f out) {
        ARM_STACK.pushPose();
        ARM_STACK.setIdentity();
        model.translateToHand(arm, ARM_STACK);
        out.set(ARM_STACK.last().pose());
        ARM_STACK.popPose();
        boolean bent = hand ? RigPose.handFrame(model, arm, SEGMENT) : RigPose.forearmFrame(model, arm, SEGMENT);
        if (bent) out.mul(SEGMENT);
        return true;
    }

    /** {@code ModelPart.translateAndRotate} as a matrix: the pivot in blocks, then Z, Y, X (part scale left out: the head is unscaled). */
    private static void partFrame(ModelPart p, Matrix4f out) {
        out.identity().translate(p.x / 16F, p.y / 16F, p.z / 16F).rotateZYX(p.zRot, p.yRot, p.xRot);
    }
}
