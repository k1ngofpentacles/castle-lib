package dev.movingcastle.castlelib.mixin.client.rig;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.rig.OwnBodyDraw;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * One-pass own body: {@code HumanoidArmorLayer.render} draws all four slots in one call (vanilla HumanoidArmorLayer.java:57-60); under c80 the own body
 * draws the chest, legs and feet as for any player and only the HEAD slot is skipped (a helmet would fill the camera). Idle: one static boolean read.
 */
@Mixin(value = HumanoidArmorLayer.class, remap = false)
public abstract class HumanoidArmorLayerOwnBodyMixin {
    @Inject(method = "renderArmorPiece(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;ILnet/minecraft/client/model/HumanoidModel;FFFFFF)V",
            at = @At("HEAD"), cancellable = true)
    private void castlelib$ownBodyNoHelmet(PoseStack pose, MultiBufferSource buffers, LivingEntity entity, EquipmentSlot slot, int light, HumanoidModel<?> model,
                                           float a, float b, float c, float d, float e, float f, CallbackInfo ci) {
        if (slot == EquipmentSlot.HEAD && OwnBodyDraw.drawing()) ci.cancel();
    }

    /**
     * Part 2: the chest piece has arm parts of its own (set visible by {@code setPartVisibility}, not copied from the player model). The arm of a hand the
     * hand pass keeps is hidden on it as well, or a sleeve would hang in the world beside vanilla's screen hand. Idle: one static boolean read.
     */
    @Inject(method = "renderArmorPiece(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;ILnet/minecraft/client/model/HumanoidModel;FFFFFF)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/layers/HumanoidArmorLayer;setPartVisibility(Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/world/entity/EquipmentSlot;)V",
                    shift = At.Shift.AFTER))
    private void castlelib$ownBodyHiddenArms(PoseStack pose, MultiBufferSource buffers, LivingEntity entity, EquipmentSlot slot, int light, HumanoidModel<?> model,
                                             float a, float b, float c, float d, float e, float f, CallbackInfo ci) {
        if (slot == EquipmentSlot.CHEST && OwnBodyDraw.worldDrawing()) dev.movingcastle.castlelib.client.rig.OwnBodyHands.hideArms(model);
    }
}
