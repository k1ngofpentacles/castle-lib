package dev.movingcastle.castlelib.mixin.client.rig;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.rig.OwnBodyDraw;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * One-pass own body (brief castle-lib-one-pass part 1, PROVISIONAL(one-pass-own-body)): with {@code own_body_view = c80} the local player's posed
 * model is drawn ONCE, in the world pass, through the entity dispatcher like any entity.
 *
 * <p>{@code LevelRenderer.renderLevel}'s entity loop skips the camera entity unless the camera is detached or the entity sleeps (vanilla
 * LevelRenderer.java:1007-1009). The {@code isDetached()} test sits after {@code entity != camera.getEntity()} in an {@code ||} chain, so it is only
 * evaluated for the camera entity itself: that one call answers true when {@link OwnBodyDraw#bodyFrame()}, THE one gate of the frame (c80, own body on,
 * first person, not F1, not spectator or sleeping, and this frame's pose for the camera was not cancelled or replaced by another mod's render handler).
 * The flags for the draw are raised by plain injects at the head and return of {@code renderEntity} (no argument boxing, no wrapper allocation for any
 * entity): a static boolean read and one reference compare per entity. Nothing runs for any entity while the gate is shut.
 */
@Mixin(value = LevelRenderer.class, remap = false)
public abstract class LevelRendererOwnBodyMixin {
    private static final String RENDER_ENTITY = "renderEntity(Lnet/minecraft/world/entity/Entity;DDDFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V";

    @ModifyExpressionValue(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;isDetached()Z"))
    private boolean castlelib$ownBodyLift(boolean detached) {
        return detached || OwnBodyDraw.bodyFrame();
    }

    @Inject(method = RENDER_ENTITY, at = @At("HEAD"))
    private void castlelib$ownBodyBegin(Entity entity, double camX, double camY, double camZ, float partial, PoseStack pose, MultiBufferSource buffers, CallbackInfo ci) {
        if (OwnBodyDraw.bodyFrame()) OwnBodyDraw.beginWorld(entity);
    }

    @Inject(method = RENDER_ENTITY, at = @At("RETURN"))
    private void castlelib$ownBodyEnd(Entity entity, double camX, double camY, double camZ, float partial, PoseStack pose, MultiBufferSource buffers, CallbackInfo ci) {
        if (OwnBodyDraw.worldDrawing()) OwnBodyDraw.endWorld();
    }
}
