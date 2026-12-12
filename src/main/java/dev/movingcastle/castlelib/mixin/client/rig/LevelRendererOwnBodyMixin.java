package dev.movingcastle.castlelib.mixin.client.rig;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.rig.OwnBodyDraw;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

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

    /**
     * The flags for the own draw are raised around the call site in {@code renderLevel}'s own entity loop, the MAIN pass only (not on
     * {@code renderEntity}'s head and return: Iris draws every entity of its shadow pass, the camera entity included, through
     * {@code LevelRendererAccessor.invokeRenderEntity}, which must see a plain player: no head cut, no front-only torso, no worldDrew). A static boolean
     * read and one reference compare per entity.
     */
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;" + RENDER_ENTITY))
    private void castlelib$ownBodyWrap(LevelRenderer self, Entity entity, double camX, double camY, double camZ, float partial, PoseStack pose,
                                       MultiBufferSource buffers, Operation<Void> original) {
        if (OwnBodyDraw.repeatDraw(entity)) return; // once per frame (part 3 item 4)
        if (!OwnBodyDraw.bodyFrame() || !OwnBodyDraw.beginWorld(entity)) {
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
