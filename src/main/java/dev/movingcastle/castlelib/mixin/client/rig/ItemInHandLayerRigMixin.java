package dev.movingcastle.castlelib.mixin.client.rig;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.rig.RigPose;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Rig P2: the held item rides the hand segment. After {@code getParentModel().translateToHand(arm, pose)} in
 * {@code ItemInHandLayer.renderArmWithItem} (invokeinterface {@code ArmedModel.translateToHand}), the pose is multiplied
 * by the hand segment's frame when the arm is bent ({@code RigPose.handFrame}); straight arms leave vanilla's path
 * untouched. Idle: one cast and one field read per held item drawn.
 */
@Mixin(value = ItemInHandLayer.class, remap = false)
public abstract class ItemInHandLayerRigMixin {
    @Inject(method = "renderArmWithItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/model/ArmedModel;translateToHand(Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;)V",
                    shift = At.Shift.AFTER))
    private void castlelib$rigHandFrame(LivingEntity entity, ItemStack stack, ItemDisplayContext context, HumanoidArm arm,
                                        PoseStack pose, MultiBufferSource buffers, int light, CallbackInfo ci) {
        RigPose.onArmWithItem(((ItemInHandLayer<?, ?>) (Object) this).getParentModel(), arm, pose);
    }

    /**
     * lq-344 S3t (PROVISIONAL(release-signal)): {@code hide_item}, third person. {@code ItemInHandLayer.renderArmWithItem}'s stack argument
     * (the only ItemStack, vanilla's {@code if (!stack.isEmpty())} guards the whole draw) reads empty while a {@code hide_item} clip hides
     * that hand's item. The hand is the arm's: the entity's main arm is the main hand.
     */
    @ModifyVariable(method = "renderArmWithItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private ItemStack castlelib$hideItem(ItemStack stack, LivingEntity entity, ItemStack stackAgain, ItemDisplayContext context, HumanoidArm arm) {
        if (stack.isEmpty()) return stack;
        net.minecraft.world.InteractionHand hand = arm == entity.getMainArm() ? net.minecraft.world.InteractionHand.MAIN_HAND : net.minecraft.world.InteractionHand.OFF_HAND;
        if (dev.movingcastle.castlelib.client.anim.AnimPlayer.itemHidden(entity, hand, stack,
                net.minecraft.client.Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false))) return ItemStack.EMPTY;
        return stack;
    }

    /** lq-197 part 2: just before the item is drawn (the hand's frame, inside the layer's push), a cast pose may aim it along the look. */
    @Inject(method = "renderArmWithItem", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderItem(Lnet/minecraft/world/entity/LivingEntity;"
                    + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Z"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void castlelib$castAim(LivingEntity entity, ItemStack stack, ItemDisplayContext context, HumanoidArm arm,
                                   PoseStack pose, MultiBufferSource buffers, int light, CallbackInfo ci) {
        // lq-214 P2b: the clip's held track first (an offset in the item frame), then the band pitch, then the cast aim
        dev.movingcastle.castlelib.client.anim.AnimHeldItem.applyThirdPerson(entity, arm, pose, net.minecraft.client.Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
        dev.movingcastle.castlelib.client.rig.BandItemPitch.apply(entity, stack, arm, pose); // rig P4c: before the aim reads the frame
        dev.movingcastle.castlelib.client.cast.CastItemAim.apply(entity, stack, arm, pose);
    }
}
