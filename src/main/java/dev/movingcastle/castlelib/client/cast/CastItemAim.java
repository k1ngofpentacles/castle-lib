package dev.movingcastle.castlelib.client.cast;

import com.leclowndu93150.thaumaturge.client.model.WandItemSpecialRenderer;
import com.leclowndu93150.thaumaturge.content.wands.ItemWand;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.rig.RigPoses;
import dev.movingcastle.castlelib.rig.RigAim;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * lq-197 part 2: while a pose with {@code "item": {"aim": true}} plays, the wand in the main arm is turned about the
 * grip so its long axis lies on the look direction (third person). Called from the item-in-hand layer just before the
 * item is drawn, where the pose stack is the hand's frame; the stack is level-space (camera-translated, world aligned),
 * so the world look needs no further turn. Wands only (the long axis comes from the host's own tip height and the
 * model's display transform, as the Bases offhand look found it). Idle cost: one map miss per held item drawn.
 * Render thread only.
 */
public final class CastItemAim {
    private static final PoseStack SCRATCH = new PoseStack();
    private static final Vector3f TIP = new Vector3f(), GRIP = new Vector3f(), LOOK = new Vector3f();
    private static final Quaternionf FRAME = new Quaternionf(), TURN = new Quaternionf(), EASED = new Quaternionf();
    private static final Quaternionf IDENTITY = new Quaternionf();
    private static boolean broken;

    private CastItemAim() {
    }

    public static void apply(LivingEntity entity, ItemStack stack, HumanoidArm arm, PoseStack pose) {
        if (broken || arm != entity.getMainArm() || !(stack.getItem() instanceof ItemWand)) return;
        float pt = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        float w = RigPoses.aimWeight(entity, pt);
        if (w <= 0F) return;
        try {
            boolean left = arm == HumanoidArm.LEFT;
            float tipY = WandItemSpecialRenderer.tipModelY(WandItemSpecialRenderer.extract(stack));
            BakedModel model = Minecraft.getInstance().getItemRenderer().getModel(stack, entity.level(), entity, 0);
            ItemDisplayContext context = left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
            SCRATCH.pushPose();
            SCRATCH.setIdentity();
            model.applyTransform(context, SCRATCH, left);
            Matrix4f display = SCRATCH.last().pose();
            // the host draws its wand turned half round x: its point (0, y, 0) is (0, -y, 0) in the display frame
            display.transformPosition(TIP.set(0.0F, -tipY, 0.0F));
            display.transformPosition(GRIP.set(0.0F, -(tipY + 1.0F), 0.0F));
            SCRATCH.popPose();
            TIP.sub(GRIP).normalize();
            Vec3 look = entity.getViewVector(pt);
            LOOK.set((float) look.x, (float) look.y, (float) look.z);
            pose.last().normal().getNormalizedRotation(FRAME);
            RigAim.turn(FRAME, TIP, LOOK, TURN);
            pose.mulPose(EASED.set(IDENTITY).slerp(TURN, w));
        } catch (LinkageError changed) {
            broken = true; // the host changed under us: draw as vanilla
        }
    }
}
