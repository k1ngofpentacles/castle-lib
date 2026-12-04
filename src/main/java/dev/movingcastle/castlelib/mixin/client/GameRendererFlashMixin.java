package dev.movingcastle.castlelib.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import dev.movingcastle.castlelib.client.combat.FlashOverHand;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * lq-406c: after {@code GameRenderer.renderLevel} (vanilla :1225-1281) has drawn the hand pass, draws the local blocker's perfect-block
 * flash particles once more over it ({@link FlashOverHand}). Needs that frame's world projection (first {@code Matrix4f} local, :1244) and
 * the world rotation (second, :1267). Idle: one null check.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererFlashMixin {
    @Inject(method = "renderLevel", at = @At("TAIL"))
    private void castlelib$flashOverHand(DeltaTracker tracker, CallbackInfo ci, @Local(ordinal = 0) Matrix4f projection,
                                         @Local(ordinal = 1) Matrix4f rotation, @Local Camera camera) {
        FlashOverHand.draw((GameRenderer) (Object) this, camera, tracker.getGameTimeDeltaPartialTick(true), projection, rotation);
    }
}
