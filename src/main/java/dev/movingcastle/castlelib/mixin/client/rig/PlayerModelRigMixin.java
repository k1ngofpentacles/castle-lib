package dev.movingcastle.castlelib.mixin.client.rig;

import dev.movingcastle.castlelib.client.rig.RigDebug;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Rig T2 debug hook, RETURN of {@code PlayerModel.setupAnim}: after super and the overlay copies (vanilla
 * PlayerModel.java:139-144, facts F-Q2). When overrides were applied the overlays are copied again so they follow.
 * Idle: one boolean read.
 */
@Mixin(value = PlayerModel.class, remap = false)
public abstract class PlayerModelRigMixin {
    @Shadow
    @Final
    private boolean slim;

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("RETURN"))
    private void castlelib$rigDebug(LivingEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks,
                                    float netHeadYaw, float headPitch, CallbackInfo ci) {
        if (!RigDebug.isActive()) return;
        PlayerModel<?> m = (PlayerModel<?>) (Object) this;
        if (RigDebug.onSetupAnim(m, entity, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch, true, slim)) {
            m.leftPants.copyFrom(m.leftLeg);
            m.rightPants.copyFrom(m.rightLeg);
            m.leftSleeve.copyFrom(m.leftArm);
            m.rightSleeve.copyFrom(m.rightArm);
            m.jacket.copyFrom(m.body);
        }
    }
}
