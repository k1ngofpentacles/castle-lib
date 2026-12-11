package dev.movingcastle.castlelib.hud.orb.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.compat.homeostatic.HomeostaticOrbClient;
import dev.movingcastle.castlelib.hud.HudConfig;
import dev.movingcastle.castlelib.keys.client.wheel.IrisRenderer;
import dev.movingcastle.castlelib.keys.client.wheel.WheelHud;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * The temperature orb's GUI layer: the orb standing on the HUD at the place of Homeostatic's blob, centre
 * {@code (guiWidth / 2, guiHeight - 40)} (v2, centred on the paired stacks). While the dial is open with its hub the wheel draws the orb itself (sunk in the
 * well), so this layer returns then. Returns at once when the orb is off, Homeostatic is missing, or there is no player.
 */
public final class OrbHud {
    /** The GUI layer id, registered right above the wheel's. */
    public static final ResourceLocation LAYER = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "temperature_orb");
    /** GUI px from the bottom of the screen to the closed orb's centre. */
    public static final int CLOSED_UP = Integer.getInteger("castlelib.debug.orb.closedUp", 40); // USER 2026-12-11 blockout v2: centred on the two-row stacks

    private OrbHud() {
    }

    /** True when the orb is to be drawn at all (by this layer or by the wheel): setting on, Homeostatic there and drawing its HUD. */
    public static boolean active() {
        return HudConfig.temperatureOrb() && HomeostaticOrbClient.available() && Minecraft.getInstance().player != null
            && HomeostaticOrbClient.shouldDraw();
    }

    /** Harness: {@code /castlelib orb <n>}. */
    public static boolean debugState(int i) {
        return OrbInputs.force(i);
    }

    public static void render(GuiGraphics gg, DeltaTracker delta) {
        if (!HudConfig.temperatureOrb() || !HomeostaticOrbClient.available()) {
            return;
        }
        if (WheelHud.irisDrawsOrb()) {
            return; // the iris layer draws the device and the orb itself while it is open here
        }
        if (!active()) {
            return;
        }
        PoseStack ps = gg.pose();
        ps.pushPose();
        ps.translate(gg.guiWidth() / 2, gg.guiHeight() - CLOSED_UP, 0.0F);
        IrisRenderer.drawDevice(gg, true); // the moat round the orb stays when the menu is closed
        ps.popPose();
    }
}
