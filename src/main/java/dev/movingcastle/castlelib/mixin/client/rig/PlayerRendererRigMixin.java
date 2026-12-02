package dev.movingcastle.castlelib.mixin.client.rig;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.rig.RigPose;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Rig P2: the first-person pose point. After {@code playermodel.setupAnim(player, 0, 0, 0, 0, 0)} in the private
 * {@code PlayerRenderer.renderHand} (vanilla PlayerRenderer.java, invokevirtual
 * {@code PlayerModel.setupAnim(LivingEntity,FFFFF)}); vanilla then zeroes the arm's and sleeve's xRot and draws them.
 * RETURN ends the mesh-cache key. Idle: one int write, two volatile reads.
 */
@Mixin(value = PlayerRenderer.class, remap = false)
public abstract class PlayerRendererRigMixin {
    @Inject(method = "renderHand(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/player/AbstractClientPlayer;Lnet/minecraft/client/model/geom/ModelPart;Lnet/minecraft/client/model/geom/ModelPart;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/model/PlayerModel;setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V",
                    shift = At.Shift.AFTER))
    private void castlelib$rigFirstPerson(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
                                          ModelPart arm, ModelPart sleeve, CallbackInfo ci) {
        RigPose.afterFirstPersonSetupAnim(((PlayerRenderer) (Object) this).getModel(), player);
    }

    @Inject(method = "renderHand(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/player/AbstractClientPlayer;Lnet/minecraft/client/model/geom/ModelPart;Lnet/minecraft/client/model/geom/ModelPart;)V",
            at = @At("RETURN"))
    private void castlelib$rigEndHand(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
                                      ModelPart arm, ModelPart sleeve, CallbackInfo ci) {
        RigPose.endDraw();
    }
}
