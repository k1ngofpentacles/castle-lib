package dev.movingcastle.castlelib.mixin.client.rig;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.rig.RigPose;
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
    @Inject(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/model/EntityModel;setupAnim(Lnet/minecraft/world/entity/Entity;FFFFF)V",
                    shift = At.Shift.AFTER))
    private void castlelib$rigPose(LivingEntity entity, float yaw, float partialTick, PoseStack pose,
                                   MultiBufferSource buffers, int light, CallbackInfo ci) {
        RigPose.afterSetupAnim(((LivingEntityRenderer<?, ?>) (Object) this).getModel(), entity, partialTick, pose);
    }

    @Inject(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("RETURN"))
    private void castlelib$rigEndDraw(LivingEntity entity, float yaw, float partialTick, PoseStack pose,
                                      MultiBufferSource buffers, int light, CallbackInfo ci) {
        RigPose.endDraw(((LivingEntityRenderer<?, ?>) (Object) this).getModel()); // rig P3: undo the waist follow
    }
}
