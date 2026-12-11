package dev.movingcastle.castlelib.keys.client.wheel;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.hud.orb.client.OrbHud;
import dev.movingcastle.castlelib.keys.wheel.WheelGeometry;
import dev.movingcastle.castlelib.keys.wheel.WheelLayoutData;
import dev.movingcastle.castlelib.keys.wheel.WheelPlacement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * The GUI layer {@code castlelib:menu_wheel}: the iris menu (replaces the astrolabe dial; the class stays as the layer entry).
 * Draws from {@link MenuWheel#state()} only. While the wheel is closed the layer is one boolean test.
 *
 * <p>Hotbar placement: the iris stands on the orb's place and rises 8 px as it unfolds (centre {@code H - 40 - 8u}); it draws
 * the moat device and the orb itself (the closed orb is {@code OrbHud}'s), or a dark pupil when there is no orb. Other
 * placements: the iris at their old pivot with a dark pupil (the orb stays where the HUD put it). The title stands centred
 * {@code 25.6 + 12} GUI px above the centre, only while the turn is at rest.
 */
final class WheelRenderer {
    /** GUI px the iris rises while it unfolds. */
    static final int RISE = 8;

    private WheelRenderer() {
    }

    /** The layer. */
    static void render(GuiGraphics gg, DeltaTracker delta) {
        if (MenuWheel.isIdle()) {
            return;
        }
        MenuWheel.State s = MenuWheel.state();
        if (!s.visible()) {
            return;
        }
        int n = s.count();
        if (n < 1 || s.menus().size() != n) {
            return;
        }
        WheelPlacement placement = s.placement();
        s.style(); // logs the one WARN for a skin that is not built yet; the iris is the only one drawn
        float e = (float) s.e();
        double u = WheelGeometry.ease(e);
        int w = gg.guiWidth();
        int h = gg.guiHeight();
        int px;
        int py;
        boolean hotbar = placement == WheelPlacement.HOTBAR;
        if (hotbar) {
            px = w / 2;
            py = (int) Math.round(h - OrbHud.CLOSED_UP - RISE * u);
        } else {
            WheelLayoutData d = WheelLayout.data();
            WheelLayoutData.Count c = d == null ? null : d.count(n);
            if (c == null) {
                return;
            }
            px = WheelGeometry.pivotX(placement, w, c.frameW);
            py = WheelGeometry.pivotY(placement, h, d.pivotUp, c.pivotInFrameY);
        }
        double turn = s.turn();
        int socket = s.picked();

        PoseStack ps = gg.pose();
        ps.pushPose();
        ps.translate(px, py, 0.0F);
        IrisRenderer.draw(gg, e, n, turn, socket);
        IrisRenderer.drawDevice(gg, hotbar && OrbHud.active());
        ps.popPose();

        // the title: game font, white with shadow, centred above the rim, only when the turn is at rest
        double ta = WheelGeometry.ease((u - .85) / .15);
        boolean atRest = Math.abs(turn - Math.round(turn)) < .05;
        if (ta > 0 && atRest && socket >= 0 && socket < n) {
            Component title = s.menus().get(socket).title();
            Minecraft mc = Minecraft.getInstance();
            int alpha = Math.max(4, Math.min(255, (int) (ta * 255.0)));
            gg.drawString(mc.font, title, px - mc.font.width(title) / 2, (int) Math.round(py - WheelGeometry.IRIS_RIM - 12),
                    (alpha << 24) | 0xFFFFFF, true);
        }
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
    }
}
