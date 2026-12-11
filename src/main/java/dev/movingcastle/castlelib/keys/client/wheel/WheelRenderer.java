package dev.movingcastle.castlelib.keys.client.wheel;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.hud.orb.client.OrbHud;
import dev.movingcastle.castlelib.hud.orb.client.OrbRenderer;
import dev.movingcastle.castlelib.keys.client.CastleKeys;
import dev.movingcastle.castlelib.keys.wheel.MenuKeyLogic;
import dev.movingcastle.castlelib.keys.wheel.WheelGeometry;
import dev.movingcastle.castlelib.keys.wheel.WheelLayoutData;
import dev.movingcastle.castlelib.keys.wheel.WheelPlacement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/**
 * Draws the astrolabe dial (round 3 manifest, round 2 manifest 3.2 to 3.7) from {@link MenuWheel#state()} only. The GUI layer
 * {@code castlelib:menu_wheel}. While the wheel is closed the layer is one boolean test.
 *
 * <p>Instrument parts are drawn at two texels per GUI px: the pose is moved to the pivot and scaled 0.5, so coordinates are
 * texels. Opacity is {@code t}; motion is {@code e}. Item icons cannot take an alpha (GuiGraphics.renderItem), so they grow with
 * {@code e} instead of fading (GUESS). Depth: {@code renderItem} lifts an icon by 150, so the picked lens sits at +170 and the
 * pearl, hub, stone and plate at +340 (round 2 manifest 5.2).
 */
final class WheelRenderer {
    private static final String NS = CastleLib.MODID;
    private static final String DIR = "textures/gui/menu_radial/astrolabe/";
    private static final ResourceLocation LENS = tex("lens"), LENS_LIT = tex("lens_lit"), LENS_SMALL = tex("lens_small"),
            LENS_SMALL_LIT = tex("lens_small_lit"), RULE = tex("rule"), PEARL = tex("pearl"), PIVOT = tex("pivot"),
            PIVOT_CANCEL = tex("pivot_cancel"), HUB = tex("hub"), KEYSTONE = tex("keystone"),
            PLATE = tex("plate");
    /** The stop stone: dark with a white cross (USER round 3b ruling), 12 GUI px, from tools/gen_temperature_orb.py. */
    private static final ResourceLocation STONE_DARK = ResourceLocation.fromNamespaceAndPath(NS, "textures/gui/temperature_orb/stone_dark.png");
    /** GUI px above the pivot where the stone sits; -1 = the layout's key_r (today 16, on the well's rim). Dev blockout, PROVISIONAL(wheel-stone-place). */
    /** Dev blockout (USER 2026-12-11 ring-around-the-orb mockups): the dial is not drawn, the rows still move apart. */
    private static final boolean HIDE_DIAL = Boolean.getBoolean("castlelib.debug.wheel.hideDial");
    private static final int STONE_UP = Integer.getInteger("castlelib.debug.wheel.stoneUp", -1);

    private static final float Z_PICKED = 170.0F;
    private static final float Z_TOP = 340.0F;
    /** Picked icon scale (round 2 manifest 3.2). */
    private static final float PICKED_ICON_SCALE = 1.25F;

    private WheelRenderer() {
    }

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(NS, DIR + name + ".png");
    }

    /** The layer. */
    static void render(GuiGraphics gg, DeltaTracker delta) {
        if (MenuWheel.isIdle()) {
            return;
        }
        MenuWheel.State s = MenuWheel.state();
        if (!s.visible() || HIDE_DIAL) {
            return;
        }
        WheelLayoutData d = WheelLayout.data();
        int n = s.count();
        WheelLayoutData.Count c = d == null ? null : d.count(n);
        if (c == null || s.menus().size() != n) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        WheelPlacement placement = s.placement();
        s.style(); // logs the one WARN for a skin that is not built yet; the astrolabe is the only one drawn
        boolean hub = WheelHud.hubMode(placement);
        float t = (float) s.t();
        float e = (float) s.e();
        int picked = s.picked();
        int w = gg.guiWidth();
        int h = gg.guiHeight();
        int pivotX = WheelGeometry.pivotX(placement, w, c.frameW);
        int pivotY = WheelGeometry.pivotY(placement, h, d.pivotUp, c.pivotInFrameY);

        PoseStack ps = gg.pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        ps.pushPose();
        ps.translate(pivotX, pivotY, 0.0F);
        ps.pushPose();
        ps.scale(0.5F, 0.5F, 1.0F);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, t);

        // 1. frame
        gg.blit(WheelLayout.frame(n), -c.pivotInFrameX, -c.pivotInFrameY, 0.0F, 0.0F, c.frameW, c.frameH, c.frameW, c.frameH);

        // 2. rule: with the hub only the part outside it, nothing while nothing is picked
        int len = s.ruleLen();
        if (hub ? picked >= 0 : true) {
            int rw = hub ? WheelGeometry.ruleWidthWithHub(len) : WheelGeometry.ruleWidthNoHub(len);
            if (rw > 0) {
                int rx = hub ? WheelGeometry.ruleStartWithHub() : WheelGeometry.ruleStartNoHub();
                Matrix4f m = ps.last().pose();
                float ang = (float) Math.toRadians(s.dir() - 90.0);
                m.rotateZ(ang);
                gg.blit(RULE, rx, -6, (float) (WheelGeometry.RULE_TEXELS - rw), 0.0F, rw, 12, WheelGeometry.RULE_TEXELS, 12);
                m.rotateZ(-ang);
            }
        }

        // 3. resting lenses with their icons
        for (int i = 0; i < n; i++) {
            if (i != picked) {
                lens(gg, mc, s.menus().get(i), c, d, i, false, e, t);
            }
        }
        // 4. the picked lens, last of the lenses
        if (picked >= 0 && picked < n) {
            ps.translate(0.0F, 0.0F, Z_PICKED);
            lens(gg, mc, s.menus().get(picked), c, d, picked, true, e, t);
            ps.translate(0.0F, 0.0F, -Z_PICKED);
        }

        ps.translate(0.0F, 0.0F, Z_TOP);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, t);
        // 5. pearl on the last menu
        int last = s.lastSlot();
        if (last >= 0 && last < n) {
            gg.blit(PEARL, c.pearlX[last] - 14, c.pearlY[last] - 14, 0.0F, 0.0F, 28, 28, 28, 28);
        }
        // 6. hub, or the round 2 pivot; stop stone (hub only)
        if (hub) {
            gg.blit(HUB, -40, -40, 0.0F, 0.0F, 80, 80, 80, 80);
            if (OrbHud.active()) {
                // the temperature orb, sunk in the hub's well: rises from its closed place to the pivot as the dial opens (2 texels per GUI px), full opacity
                ps.pushPose();
                ps.translate(0.0F, 2.0F * (d.pivotUp - OrbHud.CLOSED_UP) * (1.0F - e), 0.0F);
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                OrbRenderer.draw(gg, e);
                ps.popPose();
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, t);
            }
            int ky = -2 * (STONE_UP >= 0 ? STONE_UP : d.keyRadius);
            if (picked >= 0) {
                gg.blit(KEYSTONE, -8, ky - 8, 0.0F, 0.0F, 16, 16, 16, 16);
            } else {
                gg.blit(STONE_DARK, -12, ky - 12, 0.0F, 0.0F, 24, 24, 24, 24);
            }
        } else if (picked >= 0) {
            gg.blit(PIVOT, -12, -12, 0.0F, 0.0F, 24, 24, 24, 24);
        } else {
            gg.blit(PIVOT_CANCEL, -24, -24, 0.0F, 0.0F, 48, 48, 48, 48);
        }
        ps.popPose(); // texel pose
        ps.popPose(); // pivot

        // 7. title plate and title: only while a menu is picked; one texel per GUI px, absolute coordinates
        if (picked >= 0 && picked < n) {
            Component title = s.menus().get(picked).title();
            Font font = mc.font;
            int pw = WheelGeometry.plateWidth(font.width(title));
            int x0 = WheelGeometry.plateX0(pivotX, pw, w);
            int y0 = pivotY + d.plateDy;
            ps.pushPose();
            ps.translate(0.0F, 0.0F, Z_TOP);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, t);
            gg.blit(PLATE, x0, y0, 0.0F, 0.0F, 8, 11, 24, 11);
            gg.blit(PLATE, x0 + 8, y0, pw - 16, 11, 8.0F, 0.0F, 8, 11, 24, 11);
            gg.blit(PLATE, x0 + pw - 8, y0, 16.0F, 0.0F, 8, 11, 24, 11);
            int alpha = Math.max(4, Math.min(255, (int) (t * 255.0F)));
            gg.drawString(font, title, x0 + 11, y0 + 2, (alpha << 24) | 0xFFFFFF, true);
            ps.popPose();
        }
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
    }

    /** One lens and its icon, in the texel pose (pose scaled 0.5, origin at the pivot). */
    private static void lens(GuiGraphics gg, Minecraft mc, CastleKeys.Menu menu, WheelLayoutData.Count c, WheelLayoutData d,
                             int i, boolean lit, float e, float t) {
        int half;
        ResourceLocation tex;
        int size;
        if (c.smallLens) {
            half = lit ? d.smallLensLitHalf : d.smallLensHalf;
            tex = lit ? LENS_SMALL_LIT : LENS_SMALL;
        } else {
            half = lit ? d.lensLitHalf : d.lensHalf;
            tex = lit ? LENS_LIT : LENS;
        }
        size = half * 2;
        int tx = c.slotX[i];
        int ty = c.slotY[i];
        gg.blit(tex, tx - half, ty - half, 0.0F, 0.0F, size, size, size, size);
        float scale = e * (lit ? PICKED_ICON_SCALE : 1.0F);
        if (scale <= 0.01F) {
            return;
        }
        PoseStack ps = gg.pose();
        ps.pushPose();
        ps.translate(tx, ty, 0.0F);
        ps.scale(2.0F * scale, 2.0F * scale, 1.0F);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        gg.renderItem(menu.icon(), -8, -8);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, t);
        ps.popPose();
    }
}
