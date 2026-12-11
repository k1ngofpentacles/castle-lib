package dev.movingcastle.castlelib.hud.orb.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.hud.orb.OrbMath;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.joml.Quaternionf;

/**
 * Draws the temperature orb from the layer textures ({@code textures/gui/temperature_orb/}, tools/gen_temperature_orb.py), in
 * the order and with the alphas of the sketch's {@code orb4()} (make 'claw'): well, halo, shadow, collar, glass, inner
 * light, mote, bounce, shine, frost, claw shadows (orbA, iris5.js; no murk), claws, collar rime, open shadow, flames. The pose must already stand at the orb centre, scaled 0.5
 * (one unit is one texel; the layers are 88 x 88 texels, two texels per GUI px). Quiet when the body is comfortable: only the
 * plain orb blits; nothing is kept per tick. One client clock; the breath phase and flame angle are integrated once per frame
 * so the rhythm changes smoothly as the warning changes.
 */
public final class OrbRenderer {
    private static final double TAU = Math.PI * 2.0;
    /** The sketch's orb geometry in GUI px (ORB in round 3b). */
    private static final double R = 7.5;
    private static final double COLLAR = 9.0;
    private static final double WELL = 13.0;
    private static final int S = 88;
    private static final int HALF = S / 2;

    private static final ResourceLocation WELL_T = tex("well"), HALO = tex("halo"), HALO_WELL = tex("halo_well"), SHADOW = tex("shadow"),
        COLLAR_T = tex("collar"), GLASS_MUL = tex("glass_mul"), GLASS_ADD = tex("glass_add"), BOUNCE = tex("bounce"), CLAW_SHADOW = tex("claw_shadow"), INNER = tex("inner"),
        SHINE = tex("shine"), CLAWS = tex("claws"), OPEN_SHADOW = tex("open_shadow"), RIME = tex("rime"), COLLAR_RIME = tex("collar_rime"),
        DISC = tex("disc"), DOT = tex("dot");

    private static final OrbInputs IN = new OrbInputs();
    private static long lastNanos;
    private static double phase;
    private static double th0;

    private OrbRenderer() {
    }

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "textures/gui/temperature_orb/" + name + ".png");
    }

    /**
     * Draws the orb. {@code open} 0 = standing on the HUD, 1 = sunk in the dial's well. Does nothing when there is nothing to show;
     * leaves the shader colour at white and the blend state at the default.
     */
    public static void draw(GuiGraphics gg, float open) {
        if (!IN.read()) {
            return;
        }
        long now = Util.getNanos();
        double dt = lastNanos == 0 ? 0.0 : Math.min(0.25, (now - lastNanos) / 1.0e9);
        lastNanos = now;
        double t = now / 1.0e9 % 100000.0;
        double cold = IN.cold;
        double hot = IN.hot;
        double a = cold > 0 ? cold : hot;
        if (a > 0) {
            phase += dt / OrbMath.cycle4(a);
            if (phase > 1.0e6) {
                phase -= 1.0e6;
            }
        }
        if (hot > 0) {
            th0 = (th0 + TAU * dt / (3.6 - 2.5 * hot)) % TAU;
        }
        OrbMath.Breath b = a > 0 ? OrbMath.breath(a, phase) : new OrbMath.Breath(0, 0);
        OrbMath.Air c = OrbMath.airColour(IN.air, IN.violet);
        double glow = c.glow();

        PoseStack ps = gg.pose();
        ps.pushPose();
        if (cold > 0) {
            double amp = .35 + .65 * cold;
            double dx = Math.round(amp * b.e() * OrbMath.shake4(cold, t) * 4) / 4.0;
            double dy = Math.round(amp * .35 * b.e() * Math.sin(TAU * 7.7 * t + .6) * 4) / 4.0;
            ps.translate((float) (dx * 2), (float) (dy * 2), 0.0F);
        }
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();

        if (open > 0) {
            tint(1, 1, 1, open);
            layer(gg, WELL_T);
        }
        if (glow > .02) {
            tint(c, .55 * glow);
            layer(gg, open > .5 ? HALO_WELL : HALO);
        }
        if (open < 1) {
            tint(1, 1, 1, (1 - open) * .55);
            layer(gg, SHADOW);
        }
        tint(1, 1, 1, 1);
        layer(gg, COLLAR_T);
        tint(c, 1);
        layer(gg, GLASS_MUL);
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        tint(1, 1, 1, 1);
        layer(gg, GLASS_ADD);
        RenderSystem.defaultBlendFunc();
        if (glow > .02) {
            tint(1, 1, 1, .5 * glow);
            layer(gg, INNER);
        }
        if (IN.violet) {
            mote(gg, t);
        }
        // orbA's glass in every colour state (USER 2026-12-11): bounce crescent, one hard highlight, frost, then the talons' shadows
        // on the glass and the talons
        tint(1, 1, 1, 1);
        layer(gg, BOUNCE);
        layer(gg, SHINE);
        if (cold > 0) {
            frost(gg, cold, b, t);
        }
        tint(1, 1, 1, 1);
        layer(gg, CLAW_SHADOW);
        layer(gg, CLAWS);
        if (cold > .45) {
            tint(1, 1, 1, .75 * cold);
            layer(gg, COLLAR_RIME);
        }
        if (open > 0) {
            tint(1, 1, 1, .62 * open);
            layer(gg, OPEN_SHADOW);
        }
        if (hot > 0) {
            flames(gg, hot, b, t, open);
        }
        ps.popPose();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }

    // ------------------------------------------------------------------ pieces

    /** The violet way's second light: small, pale, never still (orb4's mote loop). */
    private static void mote(GuiGraphics gg, double t) {
        PoseStack ps = gg.pose();
        for (int i = 3; i >= 0; i--) {
            double q = t * .5 + 1 - i * .28;
            double mx = Math.cos(q) * 2.7;
            double my = Math.sin(q * 1.3) * 1.7 + .8;
            double rad = i > 0 ? 1.1 : 2.2;
            ps.pushPose();
            ps.translate((float) (mx * 2), (float) (my * 2), 0.0F);
            float sc = (float) (rad / (R + 7.0));
            ps.scale(sc, sc, 1.0F);
            RenderSystem.setShaderColor(236 / 255.0F, 214 / 255.0F, 255 / 255.0F, i > 0 ? .22F : .9F);
            layer(gg, HALO);
            ps.popPose();
            if (i == 0) {
                rect(gg, Math.round(mx * 2) - .5, Math.round(my * 2) - .5, 1, 1, 0xFFFFFFFF);
            }
        }
    }

    /** Frost: the rim stroke frame, needles with barbs, sparkles and the shimmer (orb4's frost4). */
    private static void frost(GuiGraphics gg, double a, OrbMath.Breath b, double t) {
        int k = Math.max(0, Math.min(7, (int) Math.round(a * 8) - 1));
        tint(1, 1, 1, .3 + .45 * a);
        gg.blit(RIME, -HALF, -HALF, 0.0F, (float) (S * k), S, S, S, S * 8);
        int n = 11;
        for (int i = 0; i < n; i++) {
            double ang = (i + OrbMath.h1(i, 1) * .7) / n * TAU;
            double len = (1 + 4.4 * OrbMath.h1(i, 2)) * a * (.85 + .15 * b.lvl());
            if (len < .5) {
                continue;
            }
            double c = Math.cos(ang);
            double s = Math.sin(ang);
            line(gg, c * R * 2, s * R * 2, c * (R - len) * 2, s * (R - len) * 2, 1.0, 0xEBEEFAFF);
            if (len > 2) {
                for (double q : new double[] {.9, -.9}) {
                    double mx = c * (R - len * .55);
                    double my = s * (R - len * .55);
                    double bl = len * .3;
                    line(gg, mx * 2, my * 2, (mx - Math.cos(ang + q) * bl) * 2, (my - Math.sin(ang + q) * bl) * 2, 1.0, 0xEBEEFAFF);
                }
            }
        }
        for (int i = 0; i < 4; i++) {
            if (OrbMath.h1(Math.floor(t * 6), i) > .72) {
                double ang = OrbMath.h1(i, 7) * TAU;
                double rr = R - .5 - OrbMath.h1(i, 9) * a * 4;
                rect(gg, Math.round(Math.cos(ang) * rr * 2), Math.round(Math.sin(ang) * rr * 2), 1, 1, 0xFFFFFFFF);
            }
        }
        if (b.e() > .05) {
            RenderSystem.setShaderColor(220 / 255.0F, 244 / 255.0F, 1.0F, (float) (.24 * b.e() * Math.sqrt(a)));
            layer(gg, DISC);
        }
    }

    /** Whirling flames: halo, then circles along a trailing arc (orb4's flames4), kept inside the well when the dial is open. */
    private static void flames(GuiGraphics gg, double a, OrbMath.Breath b, double t, float open) {
        int n = a < .4 ? 1 : a < .8 ? 2 : 3;
        double len = .9 + .8 * a;
        double r0 = COLLAR + 1;
        double w0 = (1.2 + .7 * a) * (1 + .35 * b.e());
        boolean inWell = open > .5;
        tint(1.0F, 90 / 255.0F, 30 / 255.0F, .3 * a * (.6 + .4 * b.e()));
        layer(gg, inWell ? HALO_WELL : HALO);
        double[][] ps = {{0xb8, 0x1f, 0x12, 1, 1}, {0xff, 0x8a, 0x1e, .62, .8}, {0xff, 0xe9, 0xa0, .32, .45}};
        for (int j = 0; j < n; j++) {
            double th = th0 + j * TAU / n;
            double fl = .82 + .36 * OrbMath.h1(Math.floor(t * 12), j);
            for (double[] p : ps) {
                RenderSystem.setShaderColor((float) (p[0] / 255), (float) (p[1] / 255), (float) (p[2] / 255), 1.0F);
                for (double s = p[4]; s >= 0; s -= .05) {
                    double ang = th - s * len;
                    double wob = Math.sin(s * 9 + t * 14 + j) * .35 * s;
                    double w = w0 * p[3] * Math.pow(1 - s / p[4], .7) * fl;
                    if (w < .22) {
                        continue;
                    }
                    double dist = r0 + wob;
                    if (inWell && dist + w > WELL) {
                        w = WELL - dist;
                        if (w < .22) {
                            continue;
                        }
                    }
                    dot(gg, Math.cos(ang) * dist, Math.sin(ang) * dist, w);
                }
            }
        }
        if (a > .5) {
            for (int i = 0; i < 3; i++) {
                double life = (t * 1.3 + OrbMath.h1(i, 11)) % 1;
                double ang = th0 - .8 + i * 2.1 - life * .9;
                double rad = r0 + 1 + life * 3.2;
                if (inWell && rad > WELL - .25) {
                    continue;
                }
                int alpha = Math.max(0, Math.min(255, (int) Math.round((1 - life) * 255)));
                rect(gg, Math.round(Math.cos(ang) * rad * 2), Math.round(Math.sin(ang) * rad * 2), 1, 1, (alpha << 24) | 0xFFBE5A);
            }
        }
    }

    // ------------------------------------------------------------------ primitives (texel units)

    private static void layer(GuiGraphics gg, ResourceLocation t) {
        gg.blit(t, -HALF, -HALF, 0.0F, 0.0F, S, S, S, S);
    }

    /** A solid circle of radius {@code r} GUI px at GUI px (x, y), from the 32 x 32 {@code dot} layer. Shader colour is set by the caller. */
    private static void dot(GuiGraphics gg, double x, double y, double r) {
        PoseStack ps = gg.pose();
        ps.pushPose();
        ps.translate((float) (x * 2), (float) (y * 2), 0.0F);
        float sc = (float) (r * 4.0 / 32.0);
        ps.scale(sc, sc, 1.0F);
        gg.blit(DOT, -16, -16, 0.0F, 0.0F, 32, 32, 32, 32);
        ps.popPose();
    }

    private static void tint(OrbMath.Air c, double alpha) {
        tint(c.r() / 255.0, c.g() / 255.0, c.b() / 255.0, alpha);
    }

    private static void tint(double r, double g, double b, double a) {
        RenderSystem.setShaderColor((float) r, (float) g, (float) b, (float) Math.max(0, Math.min(1, a)));
    }

    /**
     * A fill of any size and place in texels (the pose scales a unit square). Every fill puts the blend back: {@code fill}
     * leaves the blend off and the next texture would come out with black corners (the 0.8.6 fix in InstrumentHud.rect).
     */
    private static void rect(GuiGraphics gg, double x, double y, double w, double h, int argb) {
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F); // the fill's own colour only, not the last layer's tint
        PoseStack ps = gg.pose();
        ps.pushPose();
        ps.translate((float) x, (float) y, 0.0F);
        ps.scale((float) w, (float) h, 1.0F);
        gg.fill(0, 0, 1, 1, argb);
        ps.popPose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }

    /** A straight stroke from (x0, y0) to (x1, y1), {@code width} texels wide, butt caps. */
    private static void line(GuiGraphics gg, double x0, double y0, double x1, double y1, double width, int argb) {
        double dx = x1 - x0;
        double dy = y1 - y0;
        double len = Math.sqrt(dx * dx + dy * dy);
        if (len < 1.0e-6) {
            return;
        }
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F); // the fill's own colour only, not the last layer's tint
        PoseStack ps = gg.pose();
        ps.pushPose();
        ps.translate((float) x0, (float) y0, 0.0F);
        ps.mulPose(new Quaternionf().rotateZ((float) Math.atan2(dy, dx)));
        ps.translate(0.0F, (float) (-width / 2), 0.0F);
        ps.scale((float) len, (float) width, 1.0F);
        gg.fill(0, 0, 1, 1, argb);
        ps.popPose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }
}
