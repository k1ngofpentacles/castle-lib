package dev.movingcastle.castlelib.client.rig;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.movingcastle.castlelib.CastleLib;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/**
 * DECIDED(roll-crosshair-fade, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)).
 * The vanilla crosshair hides while the own view tumbles (USER card 2026-12-11, "Hide it while tumbling"): its alpha is {@link RollView#crosshairAlpha()}, 1
 * outside a roll, 0 between the clip's markers, a ramp over the lead-in and the recovery. Route: NeoForge's {@code RenderGuiLayerEvent} for
 * {@code VanillaGuiLayers.CROSSHAIR}: alpha 0 cancels the layer (the vanilla draw does not run), a part alpha sets the shader colour's alpha around the
 * draw ({@code GuiGraphics.blitSprite} uses the position-texture shader, which multiplies by the colour modulator) and Post puts it back. Nothing is drawn
 * in its place, no new HUD element. Idle cost: one name compare per HUD layer and, for the crosshair, two field reads.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class RollCrosshair {
    private static boolean dimmed;

    private RollCrosshair() {
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onPre(RenderGuiLayerEvent.Pre event) {
        if (!event.getName().equals(VanillaGuiLayers.CROSSHAIR)) return;
        double a = RollView.crosshairAlpha();
        if (a >= 1.0) return;
        if (a <= 0.0) {
            event.setCanceled(true);
            return;
        }
        RenderSystem.setShaderColor(1F, 1F, 1F, (float) a);
        dimmed = true;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onPost(RenderGuiLayerEvent.Post event) {
        if (dimmed && event.getName().equals(VanillaGuiLayers.CROSSHAIR)) {
            RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
            dimmed = false;
        }
    }
}
