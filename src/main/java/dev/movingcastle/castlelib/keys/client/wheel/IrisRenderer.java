package dev.movingcastle.castlelib.keys.client.wheel;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.hud.orb.client.OrbRenderer;
import dev.movingcastle.castlelib.keys.client.CastleKeys;
import dev.movingcastle.castlelib.keys.wheel.WheelGeometry;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;

/**
 * Draws the iris (USER-approved iris round 2, drawing code {@code iris2.js}: {@code iris2()}, {@code moat()}, {@code socket2()},
 * {@code irisFrame()}) from the layer textures in {@code textures/gui/temperature_orb/}. Every method expects the pose to stand at
 * the iris centre in GUI px (translated by the caller); each pushes its own 0.5 scale, so inside one unit is one texel
 * (two texels per GUI px, the iris2.js {@code K = 2}). Texture sizes are read once from the PNG header, so the layers can be
 * redrawn at any size without touching this class. A layer's centre is its canvas centre; an odd size is placed with the
 * extra half texel to the right and below (a quarter GUI px).
 *
 * <p>Costs nothing while the wheel is closed; the closed moat is one blit per layer plus six small ones.
 */
public final class IrisRenderer {
    private static final String DIR = "textures/gui/temperature_orb/";
    private static final ResourceLocation MOAT = tex("moat"), LIGHT = tex("light"), EMBER = tex("ember"), GLASS = tex("iris_glass"),
        FIBRES = tex("iris_fibres"), BLADE = tex("blade"), RIM_OPEN = tex("rim_open"), TICK = tex("tick"), IRIS_SHADOW = tex("iris_shadow"), DOT = tex("dot");

    /** The one light, from the upper left (iris4.js LIGHT): a layer's shadow falls this many GUI px down and right. */
    private static final double LIGHT_DX = .8, LIGHT_DY = 1.0;

    /** Geometry in GUI px (iris2.js {@code R2}). */
    private static final double HOUSE_OUT = 13.2;
    /** The woven rim (tools/orb/orb_layers.js, braid_strip.png): frames, frame size in texels, and the weave's constants. */
    private static final ResourceLocation BRAID = tex("braid_strip");
    private static final int BRAID_FRAMES = 32, BRAID_SIZE = 116, CELLS = 36;
    private static final double GLASS_IN = 13.8, GLASS_OUT = 24.2, BRAID_HIDDEN = HOUSE_OUT - 1.2;
    private static final double BRAID_OPEN_MID = (GLASS_OUT + 25.6) / 2, BRAID_L = Math.hypot(2 * Math.PI * BRAID_OPEN_MID / CELLS, 25.6 - GLASS_OUT);

    /** Width of the woven band at mid radius {@code rMid} (GUI px): the cell diagonal stays BRAID_L. */
    static double braidWidth(double rMid) {
        double c = 2 * Math.PI * rMid / CELLS;
        return Math.sqrt(Math.max(0, BRAID_L * BRAID_L - c * c));
    }
    private static final double RIM_OUT = WheelGeometry.IRIS_RIM;
    private static final double ITEM_R = 19.0;
    private static final float ICON = 9.0F;
    private static final double LIGHT_R = 12.4;
    private static final int LIGHTS = 6;
    private static final double TAU = Math.PI * 2.0;
    private static final float Z_ABOVE_ITEMS = 340.0F;

    private static final Map<ResourceLocation, int[]> SIZES = new HashMap<>();

    private IrisRenderer() {
    }

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, DIR + name + ".png");
    }

    /** The PNG's width and height from its IHDR chunk (cached; 1 x 1 if unreadable, with the layer then drawn tiny). */
    private static int[] size(ResourceLocation loc) {
        int[] s = SIZES.get(loc);
        if (s == null) {
            s = new int[] {1, 1};
            try (InputStream in = Minecraft.getInstance().getResourceManager().open(loc)) {
                byte[] h = in.readNBytes(24);
                if (h.length == 24) {
                    s[0] = ((h[16] & 255) << 24) | ((h[17] & 255) << 16) | ((h[18] & 255) << 8) | (h[19] & 255);
                    s[1] = ((h[20] & 255) << 24) | ((h[21] & 255) << 16) | ((h[22] & 255) << 8) | (h[23] & 255);
                }
            } catch (Exception e) {
                // missing layer: drawn as 1 texel, the log of the resource manager names it
            }
            SIZES.put(loc, s);
        }
        return s;
    }

    /** One layer centred on the pose origin (texel pose), scaled by {@code k} and turned {@code rotDeg} clockwise about the centre. */
    private static void layer(GuiGraphics gg, ResourceLocation loc, float k, float rotDeg, float r, float g, float b, float a) {
        int[] s = size(loc);
        PoseStack ps = gg.pose();
        ps.pushPose();
        if (k != 1.0F) {
            ps.scale(k, k, 1.0F);
        }
        if (rotDeg != 0.0F) {
            ps.mulPose(Axis.ZP.rotationDegrees(rotDeg));
        }
        RenderSystem.setShaderColor(r, g, b, a);
        gg.blit(loc, -(s[0] / 2), -(s[1] / 2), 0.0F, 0.0F, s[0], s[1], s[0], s[1]);
        ps.popPose();
    }

    /**
     * The iris at unfold {@code e} (0 tucked in the housing, 1 open): glass, fibres, eight blades (or, fully open, the closed rim),
     * the items, and the brass tick (no socket any more; depth pass shadows throughout). {@code turn} is the eased turn in slots, {@code socketSlot} the slot held in the socket. Nothing
     * is drawn at e = 0. Icons cannot take an alpha (GuiGraphics.renderItem), so they grow in with the unfold instead of fading.
     */
    public static void draw(GuiGraphics gg, float e, int n, double turn, int socketSlot) {
        double u = WheelGeometry.ease(e);
        if (u <= 0.0 || n < 1) {
            return;
        }
        List<CastleKeys.Menu> menus = MenuWheel.state().menus();
        PoseStack ps = gg.pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        // the woven rim (USER 2026-12-11, iris round 3, "like the Chinese finger traps but as a brass rim"): one band sliding out
        // from under the housing, stretching as it goes; strands keep their length, so its width follows from its size
        double rMid = BRAID_HIDDEN + (BRAID_OPEN_MID - BRAID_HIDDEN) * u;
        double gOut = Math.max(GLASS_IN, rMid - Math.min(braidWidth(rMid), 4.6) / 2);
        float k = (float) (gOut / GLASS_OUT);
        ps.pushPose();
        ps.scale(0.5F, 0.5F, 1.0F);
        {
            // depth pass (iris4.js): the iris lifts off the screen, its silhouette at .38 offset 1.4 x LIGHT; scaled with the unfold like the glass
            double outer = rMid + Math.min(braidWidth(rMid), 4.6) / 2 + .35;
            float ks = (float) (outer / (RIM_OUT + .35));
            ps.pushPose();
            ps.translate((float) (LIGHT_DX * 1.4 * 2), (float) (LIGHT_DY * 1.4 * 2), 0.0F);
            layer(gg, IRIS_SHADOW, ks, 0, 0, 0, 0, (float) (.38 * Math.min(1.0, u * 1.4)));
            ps.popPose();
        }
        if (u > .02 && gOut > GLASS_IN + .05) {
            layer(gg, GLASS, k, 0, 1, 1, 1, (float) Math.min(1.0, u * 1.4));
            double fa = WheelGeometry.ease((u - .55) / .45);
            if (fa > 0) {
                layer(gg, FIBRES, k, 0, 1, 1, 1, (float) fa);
            }
        }
        int frame = Math.max(0, Math.min(BRAID_FRAMES - 1, (int) Math.round(u * BRAID_FRAMES) - 1));
        RenderSystem.setShaderColor(1, 1, 1, 1);
        gg.blit(BRAID, -BRAID_SIZE / 2, -BRAID_SIZE / 2, 0.0F, (float) (frame * BRAID_SIZE), BRAID_SIZE, BRAID_SIZE, BRAID_SIZE, BRAID_SIZE * BRAID_FRAMES);
        double ia = WheelGeometry.ease((u - .6) / .4);
        if (ia > 0) {
            // the brass tick at 12 o'clock on the housing's outer edge, pointing out at the selected item (replaces the socket);
            // its own small shadow at LIGHT first, then the tick; centre 14.5 GUI px up (tick.png: base +1.5, tip -1.5)
            ps.pushPose();
            ps.translate(0.0F, -29.0F, 0.0F);
            ps.pushPose();
            ps.translate((float) (LIGHT_DX * 2), (float) (LIGHT_DY * 2), 0.0F);
            layer(gg, TICK, 1.0F, 0, 0, 0, 0, (float) (.4 * ia));
            ps.popPose();
            layer(gg, TICK, 1.0F, 0, 1, 1, 1, (float) ia);
            ps.popPose();
        }
        ps.popPose();

        if (ia > 0 && menus.size() >= n) {
            for (int i = 0; i < n; i++) {
                double ang = Math.toRadians(-90.0 + (i - turn) * 360.0 / n);
                float ix = (float) (Math.cos(ang) * ITEM_R);
                float iy = (float) (Math.sin(ang) * ITEM_R);
                float sc = (float) (ICON / 16.0 * ia);
                // depth pass: the item's own black silhouette at .35, offset (.5, .6), under it (its sprite drawn black)
                TextureAtlasSprite spr = Minecraft.getInstance().getItemRenderer().getModel(menus.get(i).icon(), null, null, 0).getParticleIcon();
                ps.pushPose();
                ps.translate(ix + .5F, iy + .6F, 0.0F);
                ps.scale(sc, sc, 1.0F);
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                gg.blit(-8, -8, 0, 16, 16, spr, 0.0F, 0.0F, 0.0F, (float) (.35 * ia));
                ps.popPose();
                ps.pushPose();
                ps.translate(ix, iy, 0.0F);
                ps.scale(sc, sc, 1.0F);
                RenderSystem.setShaderColor(1, 1, 1, 1);
                gg.renderItem(menus.get(i).icon(), -8, -8);
                ps.popPose();
                // renderItem leaves blending off: without this the wash and the socket's halo below drew opaque (harness 2026-12-11)
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                if (i != socketSlot) {
                    // iris2.js tints the items off the socket: a pale glass-blue wash (120,150,190 at .28) over a 9 px disc
                    ps.pushPose();
                    ps.translate(ix, iy, Z_ABOVE_ITEMS);
                    float ds = (float) (ICON / 32.0 * ia);
                    ps.scale(ds, ds, 1.0F);
                    RenderSystem.setShaderColor(120 / 255.0F, 150 / 255.0F, 190 / 255.0F, (float) (.28 * ia));
                    gg.blit(DOT, -16, -16, 0.0F, 0.0F, 32, 32, 32, 32);
                    ps.popPose();
                }
            }
        }
        RenderSystem.setShaderColor(1, 1, 1, 1);
    }

    /**
     * The moat device and, with {@code orb}, the orb in front of it (the orb's own effects last); without the orb the pupil is a
     * dark disc (#060508). One clock ({@code Util.getNanos}), nothing kept per tick.
     */
    public static void drawDevice(GuiGraphics gg, boolean orb) {
        double t = Util.getNanos() / 1.0e9 % 100000.0;
        PoseStack ps = gg.pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        ps.pushPose();
        ps.scale(0.5F, 0.5F, 1.0F);
        if (!orb) {
            // the pupil: a disc out to the lip (9.0 GUI px = 18 texels radius)
            ps.pushPose();
            float sc = 36.0F / 32.0F;
            ps.scale(sc, sc, 1.0F);
            RenderSystem.setShaderColor(6 / 255.0F, 5 / 255.0F, 8 / 255.0F, 1.0F);
            gg.blit(DOT, -16, -16, 0.0F, 0.0F, 32, 32, 32, 32);
            ps.popPose();
        }
        // depth pass (iris4.js): the device stands on the glass, its silhouette at .45 offset LIGHT onto what is under it
        ps.pushPose();
        ps.translate((float) (LIGHT_DX * 2), (float) (LIGHT_DY * 2), 0.0F);
        layer(gg, MOAT, 1.0F, 0, 0, 0, 0, .45F);
        ps.popPose();
        layer(gg, MOAT, 1.0F, 0, 1, 1, 1, 1);
        layer(gg, EMBER, 1.0F, 0, 255 / 255.0F, 110 / 255.0F, 40 / 255.0F, (float) (.18 + .10 * Math.sin(t * 1.7)));
        int[] ls = size(LIGHT);
        for (int i = 0; i < LIGHTS; i++) {
            double a = (i + .5) / LIGHTS * TAU;
            // light.png has its halo baked at .55 and its core at 1; the pulse is the shader alpha for both (iris2.js pulses the core .5-1)
            float p = (float) (.55 + .45 * Math.sin(t * (1.1 + .23 * i) + i * 1.9));
            int lx = (int) Math.round(Math.cos(a) * LIGHT_R * 2) - ls[0] / 2;
            int ly = (int) Math.round(Math.sin(a) * LIGHT_R * 2) - ls[1] / 2;
            RenderSystem.setShaderColor(1.0F, 200 / 255.0F, 120 / 255.0F, p);
            gg.blit(LIGHT, lx, ly, 0.0F, 0.0F, ls[0], ls[1], ls[0], ls[1]);
        }
        if (orb) {
            // the orb stands in the device: its disc shadow (radius collar + .3, black .42, offset LIGHT) under it
            ps.pushPose();
            ps.translate((float) (LIGHT_DX * 2), (float) (LIGHT_DY * 2), 0.0F);
            float dsc = (float) ((9.0 + .3) * 2 / 16.0);
            ps.scale(dsc, dsc, 1.0F);
            RenderSystem.setShaderColor(0, 0, 0, .42F);
            gg.blit(DOT, -16, -16, 0.0F, 0.0F, 32, 32, 32, 32);
            ps.popPose();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            OrbRenderer.draw(gg, 0.0F);
        }
        ps.popPose();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }
}
