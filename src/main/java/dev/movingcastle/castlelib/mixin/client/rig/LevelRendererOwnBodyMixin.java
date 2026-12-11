package dev.movingcastle.castlelib.mixin.client.rig;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.rig.OwnBodyDraw;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * One-pass own body (brief castle-lib-one-pass part 1, PROVISIONAL(one-pass-own-body)): with {@code own_body_view = c80} the local player's posed
 * model is drawn ONCE, in the world pass, through the entity dispatcher like any entity.
 *
 * <p>{@code LevelRenderer.renderLevel}'s entity loop skips the camera entity unless the camera is detached or the entity sleeps (vanilla
 * LevelRenderer.java:1007-1009). The {@code isDetached()} test sits after {@code entity != camera.getEntity()} in an {@code ||} chain, so it is only
 * evaluated for the camera entity itself: that one call answers true when {@link OwnBodyDraw#wantedNow()} (c80, own body on, first person, not F1,
 * not spectator or sleeping). The draw call is wrapped to raise {@link OwnBodyDraw#worldDrawing()} for the player only, so the head, the hat and the
 * layers but the held item are hidden while it draws. Idle: one enum read for the camera entity, nothing for any other entity.
 */
@Mixin(value = LevelRenderer.class, remap = false)
public abstract class LevelRendererOwnBodyMixin {
    @ModifyExpressionValue(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;isDetached()Z"))
    private boolean castlelib$ownBodyLift(boolean detached) {
        return detached || OwnBodyDraw.wantedNow();
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderEntity(Lnet/minecraft/world/entity/Entity;DDDFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V"))
    private void castlelib$ownBodyDraw(LevelRenderer self, Entity entity, double camX, double camY, double camZ, float partial, PoseStack pose,
                                       MultiBufferSource buffers, Operation<Void> original) {
        if (!OwnBodyDraw.beginWorld(entity)) {
            original.call(self, entity, camX, camY, camZ, partial, pose, buffers);
            return;
        }
        try {
            original.call(self, entity, camX, camY, camZ, partial, pose, buffers);
        } finally {
            OwnBodyDraw.endWorld();
        }
    }
}
