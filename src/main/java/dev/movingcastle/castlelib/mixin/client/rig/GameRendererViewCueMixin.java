package dev.movingcastle.castlelib.mixin.client.rig;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.anim.AnimViewCue;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Animation batch 0 part D: the first-person eye motion. At every RETURN of {@code GameRenderer.bobHurt(PoseStack, float)}
 * (vanilla GameRenderer.java:882, private, descriptor {@code (Lcom/mojang/blaze3d/vertex/PoseStack;F)V}; the method has two
 * early returns, all are RETURN points) the cue of the local player's playing clips goes onto the pose stack. Vanilla calls it
 * twice a frame: in {@code renderLevel} (GameRenderer.java:1246, the world's view) and in {@code renderItemInHand}
 * (GameRenderer.java:939, the hand's), so the world and the hand move together. Idle: one volatile boolean and a return.
 */
@Mixin(value = GameRenderer.class, remap = false)
public abstract class GameRendererViewCueMixin {
    /**
     * One-pass own body (part 1 item 6, USER card 2026-12-11 "On: full motion; off: steadied head (Recommended)"): while the posed head drives the camera
     * (c80), vanilla's walk bob ({@code bobView}, GameRenderer.java:908, called from :941 and :1248 only with the view-bobbing option on) is not applied:
     * the posed head's own movement replaces it. The hurt tilt ({@code bobHurt}) stays. Idle: one static boolean read.
     */
    @Inject(method = "bobView(Lcom/mojang/blaze3d/vertex/PoseStack;F)V", at = @At("HEAD"), cancellable = true)
    private void castlelib$noWalkBob(PoseStack pose, float partialTick, CallbackInfo ci) {
        if (dev.movingcastle.castlelib.client.rig.RigHeadEyeRecord.drivesView()) ci.cancel();
    }

    @Inject(method = "bobHurt(Lcom/mojang/blaze3d/vertex/PoseStack;F)V", at = @At("RETURN"))
    private void castlelib$viewCue(PoseStack pose, float partialTick, CallbackInfo ci) {
        AnimViewCue.apply(pose, partialTick);
    }
}
