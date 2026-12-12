package dev.movingcastle.castlelib.mixin.client.rig;

import com.mojang.blaze3d.vertex.PoseStack;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.movingcastle.castlelib.client.anim.AnimPlayer;
import dev.movingcastle.castlelib.client.rig.RigPose;
import dev.movingcastle.castlelib.rig.anim.AnimMask;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Rig P2: the third-person pose point. After {@code this.model.setupAnim(...)} in {@code LivingEntityRenderer.render}
 * (vanilla LivingEntityRenderer.java:119, invokevirtual {@code EntityModel.setupAnim(Entity,FFFFF)}), so subclass arm
 * code (zombie, skeleton) has run; before the model, armour layers and held items draw. Fires {@code RigPoseEvent}, then
 * the rig debug overrides and dump. RETURN ends the mesh-cache key. Idle: one int write, two volatile reads.
 */
@Mixin(value = LivingEntityRenderer.class, remap = false)
public abstract class LivingEntityRendererRigMixin {
    /**
     * lq-440 part D, PROVISIONAL(own-body-look-down): while the own body is drawn in first person, only the item-in-hand layer draws (the held item of a
     * posed carry arm); armour, head items, cape, elytra and the rest stay out (a helmet would hang around the camera). Idle: one static boolean read per layer.
     */
    @com.llamalad7.mixinextras.injector.v2.WrapWithCondition(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/Entity;FFFFFF)V"))
    private boolean castlelib$ownBodyLayers(net.minecraft.client.renderer.entity.layers.RenderLayer<?, ?> layer, PoseStack pose, MultiBufferSource buffers, int light,
                                            net.minecraft.world.entity.Entity entity, float a, float b, float c, float d, float e, float f) {
        // one-pass own body: every layer as for another player except what hangs at the head (OwnBodyDraw.layerShown); no wrapper object, no boxing
        return !dev.movingcastle.castlelib.client.rig.OwnBodyDraw.drawing() || dev.movingcastle.castlelib.client.rig.OwnBodyDraw.layerShown(layer, (LivingEntity) entity);
    }

    /**
     * One-pass own body (part 1 item 5): the own draw uses the live view yaw for the head ({@code LocalPlayer.getViewYRot}), not the lerp of the
     * per-tick {@code yHeadRot} (vanilla LivingEntityRenderer.java:60, the second {@code Mth.rotLerp} of {@code render}; the first is the body's), so the
     * arms and the face eye do not lag a fast turn. Every other entity and draw: vanilla's value. Idle: one static boolean read.
     */
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;rotLerp(FFF)F", ordinal = 1))
    private float castlelib$liveHeadYaw(float vanilla, @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) LivingEntity entity,
                                        @com.llamalad7.mixinextras.sugar.Local(argsOnly = true, ordinal = 1) float partial) {
        return dev.movingcastle.castlelib.client.rig.OwnBodyDraw.drawing() ? dev.movingcastle.castlelib.client.rig.OwnBodyDraw.headYaw(entity, partial, vanilla) : vanilla;
    }

    @Inject(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/model/EntityModel;setupAnim(Lnet/minecraft/world/entity/Entity;FFFFF)V",
                    shift = At.Shift.AFTER))
    private void castlelib$rigPose(LivingEntity entity, float yaw, float partialTick, PoseStack pose,
                                   MultiBufferSource buffers, int light, CallbackInfo ci) {
        RigPose.afterSetupAnim(((LivingEntityRenderer<?, ?>) (Object) this).getModel(), entity, partialTick, pose);
    }

    /**
     * lq-344 S3b: swing suppression, third person. {@code render} sets {@code this.model.attackTime = this.getAttackAnim(entity, partialTicks)}
     * (vanilla LivingEntityRenderer.java:55, invokevirtual {@code getAttackAnim(LivingEntity;F)F}); it reads 0 while a {@code suppress_swing}
     * clip holds the entity's main arm group. A swing with no such clip keeps vanilla's motion. Idle: one boolean read.
     */
    @WrapOperation(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;getAttackAnim(Lnet/minecraft/world/entity/LivingEntity;F)F"))
    private float castlelib$noSwing(LivingEntityRenderer<?, ?> self, LivingEntity entity, float partialTick, Operation<Float> original) {
        float swing = original.call(self, entity, partialTick);
        if (swing != 0F && AnimPlayer.suppressesSwing(entity, AnimMask.G_MAIN_ARM, false, partialTick)) return 0F;
        return swing;
    }

    @Inject(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("RETURN"))
    private void castlelib$rigEndDraw(LivingEntity entity, float yaw, float partialTick, PoseStack pose,
                                      MultiBufferSource buffers, int light, CallbackInfo ci) {
        RigPose.endDraw(((LivingEntityRenderer<?, ?>) (Object) this).getModel()); // rig P3: undo the waist follow
    }
}
