package dev.movingcastle.castlelib.mixin.client.rig;

import dev.movingcastle.castlelib.client.rig.RigDebug;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Rig T2 debug hook, RETURN of {@code HumanoidModel.setupAnim} (after {@code hat.copyFrom(head)}, vanilla
 * HumanoidModel.java:265). Player models are left to {@link PlayerModelRigMixin} (their setupAnim calls this one first,
 * then copies the sleeves), so each model is handled once. Idle: one boolean read.
 */
@Mixin(value = HumanoidModel.class, remap = false)
public abstract class HumanoidModelRigMixin {
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("RETURN"))
    private void castlelib$rigDebug(LivingEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks,
                                    float netHeadYaw, float headPitch, CallbackInfo ci) {
        if (!RigDebug.isActive()) return;
        Object self = this;
        if (self instanceof PlayerModel<?>) return;
        RigDebug.onSetupAnim((HumanoidModel<?>) self, entity, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch,
                false, false);
    }
}
