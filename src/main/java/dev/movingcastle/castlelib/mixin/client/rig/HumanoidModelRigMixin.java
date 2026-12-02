package dev.movingcastle.castlelib.mixin.client.rig;

import dev.movingcastle.castlelib.client.rig.RigLayers;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Rig hooks on {@code HumanoidModel}.
 * <ul>
 * <li>HEAD of {@code setupAnim} (rig P1): zero the hinges of the chained base parts (body, arms, legs), so a pose sets
 * them each frame and the first-person hand pass draws straight unless a pose source bends it. Idle: five null
 * checks.</li>
 * <li>RETURN of {@code copyPropertiesTo} (rig P2): the target model (armour) takes the hinges where vanilla copies the
 * angles. Idle: five null checks.</li>
 * </ul>
 * The rig T2 debug hook and the P2 pose event moved to {@code LivingEntityRendererRigMixin} (after the subclass
 * setupAnim of zombies and skeletons).
 */
@Mixin(value = HumanoidModel.class, remap = false)
public abstract class HumanoidModelRigMixin {
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("HEAD"))
    private void castlelib$rigClearHinges(LivingEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks,
                                          float netHeadYaw, float headPitch, CallbackInfo ci) {
        if (RigLayers.active()) RigLayers.clearHinges((HumanoidModel<?>) (Object) this);
    }

    @Inject(method = "copyPropertiesTo(Lnet/minecraft/client/model/HumanoidModel;)V", at = @At("RETURN"))
    private void castlelib$rigCopyHinges(HumanoidModel<?> target, CallbackInfo ci) {
        if (RigLayers.active()) RigLayers.copyHinges((HumanoidModel<?>) (Object) this, target);
    }
}
