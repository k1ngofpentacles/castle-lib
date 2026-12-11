package dev.movingcastle.castlelib.mixin.homeostatic;

import dev.movingcastle.castlelib.hud.orb.client.OrbHud;
import dev.movingcastle.castlelib.compat.homeostatic.HomeostaticWaterClient;
import dev.movingcastle.castlelib.hud.HudConfig;
import homeostatic.overlay.OverlayManager;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Leaves Homeostatic's own water bar out while Castle Lib's water instrument is on (HUD instruments part 3), and its
 * temperature blob ({@code renderTemperatureOverlay}) out while the temperature orb is on (setting {@code temperature_orb}).
 * Client only, optional config, applied only with Homeostatic loaded. Everything else of Homeostatic stays.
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

    @Inject(method = "renderTemperatureOverlay", at = @At("HEAD"), cancellable = true, remap = false)
    private void castlelib$temperatureBlobLeftOut(GuiGraphics guiGraphics, CallbackInfo ci) {
        // one predicate with the orb's draw (triage row 14): the blob is left out exactly when the orb is drawn (OrbHud.active)
        if (OrbHud.active()) {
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
