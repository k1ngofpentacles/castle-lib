package dev.movingcastle.castlelib.mixin.client.rig;

import dev.movingcastle.castlelib.client.rig.RigLayers;
import dev.movingcastle.castlelib.client.rig.RigPlayerModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * RETURN of {@code PlayerModel.setupAnim} (rig P1): the overlays take their limb's hinges. Exposes the private
 * {@code slim} flag ({@link RigPlayerModel}, rig P2: the dump and the slim item shift). The T2 debug hook moved to
 * {@code LivingEntityRendererRigMixin} in rig P2. Idle: five hinge copies of null arrays.
 */
@Mixin(value = PlayerModel.class, remap = false)
public abstract class PlayerModelRigMixin implements RigPlayerModel {
    @Shadow
    @Final
    private boolean slim;

    @Override
    public boolean castlelib$slim() {
        return slim;
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("RETURN"))
    private void castlelib$rigOverlays(LivingEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks,
                                       float netHeadYaw, float headPitch, CallbackInfo ci) {
        dev.movingcastle.castlelib.client.rig.RigEyeHead.bow((PlayerModel<?>) (Object) this, entity, netHeadYaw, headPitch); // lq-440 A: head bows on the neck hinges
        if (RigLayers.active()) RigLayers.copyOverlayHinges((PlayerModel<?>) (Object) this); // sleeves, pants, jacket
    }
}
