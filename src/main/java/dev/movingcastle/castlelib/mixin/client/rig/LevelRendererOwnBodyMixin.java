package dev.movingcastle.castlelib.mixin.client.rig;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.rig.OwnBodyDraw;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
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
 * The flags for the draw are raised by a {@code WrapWithCondition} before and an inject after the call site in the loop (no Operation object, no argument
 * boxing, no allocation for any entity; part 2b item 7): a static boolean read and one reference compare per entity. Nothing runs for any entity while the gate is shut.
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
    @WrapWithCondition(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;" + RENDER_ENTITY))
    private boolean castlelib$ownBodyBefore(LevelRenderer self, Entity entity, double camX, double camY, double camZ, float partial, PoseStack pose,
                                            MultiBufferSource buffers) {
        // part 2b item 7: a WrapWithCondition hands its arguments over as plain parameters (no Operation object, no boxing, no allocation for any entity);
        // false skips the call: the once-per-frame guard (part 3 item 4)
        if (OwnBodyDraw.repeatDraw(entity)) return false;
        if (OwnBodyDraw.bodyFrame()) OwnBodyDraw.beginWorld(entity); // raises the flags for the local player only
        return true;
    }

    /** The flags go down right after the call site (a skipped call finds them down already: {@code endWorld} returns at once). */
    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;" + RENDER_ENTITY, shift = At.Shift.AFTER))
    private void castlelib$ownBodyAfter(CallbackInfo ci) {
        OwnBodyDraw.endWorld();
    }
}
