package dev.movingcastle.castlelib.mixin.homeostatic;

import dev.movingcastle.castlelib.compat.homeostatic.HomeostaticWaterClient;
import dev.movingcastle.castlelib.hud.HudConfig;
import homeostatic.overlay.OverlayManager;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Leaves Homeostatic's own water bar out while Castle Lib's water instrument is on (HUD instruments part 3). Client only,
 * optional config, applied only with Homeostatic loaded. The temperature overlay and everything else of Homeostatic stay.
 * The wetness overlay is drawn from inside {@code renderWaterOverlay}; it is drawn here so it stays.
 */
@Mixin(value = OverlayManager.class, remap = false)
public abstract class OverlayManagerWaterMixin {
    @Inject(method = "renderWaterOverlay", at = @At("HEAD"), cancellable = true, remap = false)
    private void castlelib$waterBarLeftOut(GuiGraphics guiGraphics, int rightHeight, CallbackInfo ci) {
        if (HudConfig.instruments() && HomeostaticWaterClient.available()) {
            OverlayManager.INSTANCE.render(guiGraphics, OverlayManager.INSTANCE.wetnessOverlay, false, 0);
            ci.cancel();
        }
    }

    @Inject(method = "renderHydrationOverlay", at = @At("HEAD"), cancellable = true, remap = false)
    private void castlelib$hydrationPreviewLeftOut(GuiGraphics guiGraphics, int rightHeight, CallbackInfo ci) {
        if (HudConfig.instruments() && HomeostaticWaterClient.available()) {
            ci.cancel();
        }
    }
}
