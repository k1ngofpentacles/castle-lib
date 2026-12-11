package dev.movingcastle.castlelib.hud.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.movingcastle.castlelib.compat.homeostatic.HomeostaticWaterClient;
import dev.movingcastle.castlelib.hud.HeartLook;
import dev.movingcastle.castlelib.hud.InstrumentMath;
import dev.movingcastle.castlelib.hud.InstrumentMath.Kind;
import dev.movingcastle.castlelib.hud.Style;
import dev.movingcastle.castlelib.hud.HudConfig;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;

/**
 * Draws the HUD instruments (design note "How it is built" item 3). Everything is composed from the part-1 textures by blits;
 * the maths is {@link InstrumentMath}. Drawing happens in texel space (two texels per GUI px, the textures' own scale): the pose is
 * scaled by one half and coordinates are texels. Per frame an instrument costs: up to 8 halo blits, frame, 2 fill blits (air: up to
 * 8), edge fill, needle fills (air), overlay, 2 lamp fills, 1 lamp halo, label: 14 in the worst stage, 6 when full.
 */
public final class InstrumentHud {
    private static final int TW = 142, TH = 14, GX0 = 8, GLASS_ROWS_Y = 2, GLASS_H = 10;
    private static final int ATLAS_W = 126, ATLAS_H = 1650;

    private static final ResourceLocation[] FRAME = new ResourceLocation[5], FILL = new ResourceLocation[5],
            OVER = new ResourceLocation[5], LABEL = new ResourceLocation[5];
    private static ResourceLocation HALO;
    /** The style the texture locations above were built from (render thread only). */
    private static Style texFor;
    private static final InstrumentMath.Frame[] FRAMES = new InstrumentMath.Frame[5];
    private static final InstrumentMath.SurgeTracker[] SURGE = new InstrumentMath.SurgeTracker[5];

    static {
        for (Kind k : Kind.values()) {
            int i = k.ordinal();
            FRAMES[i] = new InstrumentMath.Frame();
            SURGE[i] = new InstrumentMath.SurgeTracker();
        }
    }

    private InstrumentHud() {
    }

    private static ResourceLocation tex(String template, Kind k) {
        return ResourceLocation.parse(template.replace("{file}", k.file));
    }

    /** Rebuilds the texture locations when a reload published a new style (the paths are data). */
    private static void ensureTextures(Style s) {
        if (texFor == s) {
            return;
        }
        for (Kind k : Kind.values()) {
            int i = k.ordinal();
            FRAME[i] = tex(s.texFrame, k);
            FILL[i] = tex(s.texFill, k);
            OVER[i] = tex(s.texOver, k);
            LABEL[i] = tex(s.texLabel, k);
        }
        HALO = ResourceLocation.parse(s.texHalo);
        texFor = s;
    }

    /** Seconds: client game time plus partial tick. */
    public static double seconds(Minecraft mc, DeltaTracker delta) {
        long ticks = mc.level == null ? 0L : mc.level.getGameTime();
        return (ticks + delta.getGameTimeDeltaPartialTick(false)) / 20.0;
    }

    /** The one reused holder {@link #heartLook} refills; never allocated per frame. */
    private static final HeartLook LOOK = new HeartLook(false, false, false, 0, false);

    /**
     * The heart look hook: the vanilla {@code HeartType.forPlayer} flags (poison, wither, frozen; {@link HeartLook#state} picks
     * in that order), hardcore from the level data, absorption over max health capped at 1. Computed only while drawing health
     * (it refills the one shared holder, valid until the next call). Only NORMAL is drawn for now. PROVISIONAL(hud-p3-1): NeoForge's
     * {@code PlayerHeartTypeEvent} is not read (it would be a bus post per frame and vanilla's {@code forPlayer} is package-private).
     */
    public static HeartLook heartLook(Player p, Minecraft mc) {
        double max = Math.max(1.0, p.getAttributeValue(Attributes.MAX_HEALTH));
        boolean hardcore = mc.level != null && mc.level.getLevelData().isHardcore();
        return LOOK.set(p.hasEffect(MobEffects.POISON), p.hasEffect(MobEffects.WITHER), p.isFullyFrozen(),
                HeartLook.absorptionFraction(p.getAbsorptionAmount(), max), hardcore);
    }

    // ---- layout: paired stacks, orb in a gap (USER 2026-12-11, blockout v2) ------------------------------------------------
    /** GUI px each side's rows stand outward of the hotbar edge, so the orb has a clear gap (v2: 4; dev override castlelib.debug.hud.gap). */
    private static final int GAP = Integer.getInteger("castlelib.debug.hud.gap", 4);
    /** The armour row is drawn even with no armour, so both stacks always have two rows (v2; dev override castlelib.debug.hud.armorAlways=false). */
    private static final boolean ARMOR_ALWAYS = !"false".equals(System.getProperty("castlelib.debug.hud.armorAlways"));

    private static int leftX(GuiGraphics gg) {
        return gg.guiWidth() / 2 - 91 - GAP;
    }

    private static int rightX(GuiGraphics gg) {
        return gg.guiWidth() / 2 + 91 + GAP;
    }

    // ---- the four vanilla rows, same gating and the same height steps -------------------------------------------------

    public static void health(GuiGraphics gg, DeltaTracker delta, Minecraft mc, Player p) {
        double max = Math.max(1.0, Math.max(p.getAttributeValue(Attributes.MAX_HEALTH), p.getHealth()));
        int y = gg.guiHeight() - mc.gui.leftHeight;
        draw(gg, Kind.HEALTH, leftX(gg), y, p.getHealth() / max, seconds(mc, delta), heartLook(p, mc));
        mc.gui.leftHeight += InstrumentMath.ROW_STEP;
    }

    public static void armor(GuiGraphics gg, DeltaTracker delta, Minecraft mc, Player p) {
        int armor = p.getArmorValue();
        if (armor <= 0 && !ARMOR_ALWAYS) {
            return;
        }
        int y = gg.guiHeight() - mc.gui.leftHeight;
        draw(gg, Kind.ARMOR, leftX(gg), y, armor / 20.0, seconds(mc, delta), null);
        mc.gui.leftHeight += InstrumentMath.ROW_STEP;
    }

    public static void food(GuiGraphics gg, DeltaTracker delta, Minecraft mc, Player p) {
        if (p.getVehicle() instanceof LivingEntity v && v.showVehicleHealth() && (int) (v.getMaxHealth() + 0.5F) / 2 > 0) {
            return; // vanilla shows the mount's hearts here instead
        }
        int y = gg.guiHeight() - mc.gui.rightHeight;
        draw(gg, Kind.HUNGER, rightX(gg), y, p.getFoodData().getFoodLevel() / 20.0, seconds(mc, delta), null);
        mc.gui.rightHeight += InstrumentMath.ROW_STEP;
    }

    public static void air(GuiGraphics gg, DeltaTracker delta, Minecraft mc, Player p) {
        int max = p.getMaxAirSupply(), now = Math.min(p.getAirSupply(), max);
        if (p.isEyeInFluid(FluidTags.WATER) || now < max) {
            int y = gg.guiHeight() - mc.gui.rightHeight;
            draw(gg, Kind.AIR, rightX(gg), y, Math.max(0, now) / (double) Math.max(1, max), seconds(mc, delta), null);
            mc.gui.rightHeight += InstrumentMath.ROW_STEP;
        }
        drawWater(gg, delta, mc, p);
    }

    /** The water instrument above air (or above hunger when no air row shows): only with Homeostatic, +10 to rightHeight. */
    static void drawWater(GuiGraphics gg, DeltaTracker delta, Minecraft mc, Player p) {
        if (!HomeostaticWaterClient.available()) {
            return;
        }
        double level = HomeostaticWaterClient.level(p);
        if (level < 0) {
            return;
        }
        int y = gg.guiHeight() - mc.gui.rightHeight;
        draw(gg, Kind.THIRST, rightX(gg), y, level, seconds(mc, delta), null);
        mc.gui.rightHeight += InstrumentMath.ROW_STEP;
    }

    // ---- one instrument --------------------------------------------------------------------------------------------

    /**
     * @param rowX GUI x of the row's edge: left kinds the row's left edge (label there), right kinds its right edge
     * @param rowY GUI y of the row (the label's top; the tube stands one px lower)
     * @param look the heart look (health only; part 3 reads it, part 2 draws NORMAL always)
     */
    static void draw(GuiGraphics gg, Kind kind, int rowX, int rowY, double frac, double t, HeartLook look) {
        int ki = kind.ordinal();
        boolean right = kind.right;
        Style st = InstrumentStyle.get();
        ensureTextures(st);
        double surge = SURGE[ki].update(frac, t, st.surgeSeconds, st.surgeStaleSeconds);
        InstrumentMath.Frame f = FRAMES[ki];
        f.compute(st, kind, frac, t, surge, HudConfig.warnAt(), HudConfig.worstAt());
        int labelX = right ? rowX - 9 : rowX;
        int tubeX = right ? rowX - 81 : rowX + 10;
        int ox = tubeX * 2, oy = (rowY + 1) * 2;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        gg.pose().pushPose();
        gg.pose().scale(0.5F, 0.5F, 1.0F);
        // glow round the tube (beneath it): the style's number of halos along it
        if (f.tubeHalo > 0) {
            int halo = st.kinds[ki].halo, hn = st.tubeHaloCount, hr = st.tubeHaloRadius;
            float r = ((halo >> 16) & 255) / 255f, g = ((halo >> 8) & 255) / 255f, b = (halo & 255) / 255f;
            gg.setColor(r, g, b, (float) f.tubeHalo);
            for (int i = 0; i < hn; i++) {
                int cx = ox + (int) Math.round(TW * (i + 0.5) / hn), cy = oy + TH / 2;
                gg.blit(HALO, cx - hr, cy - hr, 2 * hr, 2 * hr, 0, 0, 16, 16, 16, 16);
            }
            gg.setColor(1, 1, 1, 1);
        }
        gg.blit(FRAME[ki], ox, oy, TW, TH, 0, 0, TW, TH, TW, TH);
        fill(gg, st, kind, f, ox, oy);
        gg.blit(OVER[ki], ox, oy, TW, TH, 0, 0, TW, TH, TW, TH);
        lamp(gg, st, f, ox, oy, right);
        gg.blit(LABEL[ki], labelX * 2 - 1, rowY * 2 - 1, 20, 20, 0, 0, 20, 20, 20, 20);
        gg.pose().popPose();
        RenderSystem.disableBlend();
    }

    private static void strip(GuiGraphics gg, Kind kind, int strip, int ox, int oy, int n, boolean right, float alpha) {
        int ki = kind.ordinal();
        int atlasH = kind == Kind.ARMOR ? GLASS_H : ATLAS_H;
        if (alpha < 1f) {
            gg.setColor(1, 1, 1, alpha);
        }
        if (right) {
            gg.blit(FILL[ki], ox + GX0 + ATLAS_W - n, oy + GLASS_ROWS_Y, n, GLASS_H, n, strip * GLASS_H, -n, GLASS_H, ATLAS_W, atlasH);
        } else {
            gg.blit(FILL[ki], ox + GX0, oy + GLASS_ROWS_Y, n, GLASS_H, 0, strip * GLASS_H, n, GLASS_H, ATLAS_W, atlasH);
        }
        if (alpha < 1f) {
            gg.setColor(1, 1, 1, 1);
        }
    }

    /** One texel column of the fill, {@code pos} texels from the filling end. */
    private static void column(GuiGraphics gg, Kind kind, int strip, int ox, int oy, int pos, boolean right, float alpha) {
        int ki = kind.ordinal();
        int atlasH = kind == Kind.ARMOR ? GLASS_H : ATLAS_H;
        gg.setColor(1, 1, 1, alpha);
        int x = right ? ox + GX0 + ATLAS_W - 1 - pos : ox + GX0 + pos;
        gg.blit(FILL[ki], x, oy + GLASS_ROWS_Y, 1, GLASS_H, pos, strip * GLASS_H, 1, GLASS_H, ATLAS_W, atlasH);
        gg.setColor(1, 1, 1, 1);
    }

    private static int column(boolean right, int ox, int pos) {
        return right ? ox + GX0 + ATLAS_W - 1 - pos : ox + GX0 + pos;
    }

    private static void fill(GuiGraphics gg, Style st, Kind kind, InstrumentMath.Frame f, int ox, int oy) {
        final int fade = st.airFadeTexels;
        int n = f.covered();
        boolean right = kind.right;
        if (n > 0) {
            int body = kind == Kind.AIR ? Math.max(0, (int) Math.floor(f.fc - fade) + 1) : n;
            body = Math.min(body, n);
            if (body > 0) {
                strip(gg, kind, f.stripLo, ox, oy, body, right, 1f);
                if (f.stripHi != f.stripLo) {
                    strip(gg, kind, f.stripHi, ox, oy, body, right, (float) f.stripWeight);
                }
            }
            if (kind == Kind.AIR) {
                // the last texels fade into the empty glass; nearest strip, no cross-fade (PROVISIONAL(hud-p2-3))
                int near = f.stripWeight >= 0.5 ? f.stripHi : f.stripLo;
                for (int pos = body; pos < n; pos++) {
                    float al = (float) InstrumentMath.clamp01((f.fc - pos) / fade);
                    if (al > 0) {
                        column(gg, kind, near, ox, oy, pos, right, al);
                    }
                }
            } else if (kind != Kind.ARMOR) {
                // the edge highlight: the last texel towards the lit colour by 0.3 (thirst: not the transparent rows 0 and 1)
                int top = kind == Kind.THIRST ? GLASS_ROWS_Y + 2 : GLASS_ROWS_Y;
                Style.KindStyle ks = st.kinds[kind.ordinal()];
                int argb = (alpha(st.edgeLighten) << 24) | (ks.litR << 16) | (ks.litG << 8) | ks.litB;
                for (int e = 0; e < st.edgeTexels && n - 1 - e >= 0; e++) {
                    int x = column(right, ox, n - 1 - e);
                    rect(gg, x, oy + top, x + 1, oy + GLASS_ROWS_Y + GLASS_H, argb);
                }
            }
        }
        if (kind == Kind.AIR) {
            int nd = f.needleColumn();
            int x = column(right, ox, nd);
            rect(gg, x, oy + GLASS_ROWS_Y, x + 1, oy + GLASS_ROWS_Y + GLASS_H, 0xFF000000 | rgb(st.needle));
            if (nd + 1 < InstrumentMath.GLASS_TEXELS) {
                int x2 = column(right, ox, nd + 1);
                rect(gg, x2, oy + GLASS_ROWS_Y, x2 + 1, oy + GLASS_ROWS_Y + GLASS_H, (alpha(st.needleShadeNext) << 24) | rgb(st.needleShade));
            }
        }
    }

    /**
     * {@code GuiGraphics.fill} outside a managed draw flushes at once, and the gui render type's clear state switches blending
     * off ({@code RenderStateShard.TRANSLUCENT_TRANSPARENCY}). Every blit after it then drew opaque: the overlay's dark glass
     * covered the fill and the label corners turned black (GitHub issue 1, 0.8.6). So each fill puts the blend back.
     */
    private static void rect(GuiGraphics gg, int x0, int y0, int x1, int y1, int argb) {
        gg.fill(x0, y0, x1, y1, argb);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }

    private static int alpha(double a) {
        return Math.max(0, Math.min(255, (int) Math.round(a * 255)));
    }

    private static int rgb(int[] c) {
        return (c[0] << 16) | (c[1] << 8) | c[2];
    }

    private static void lamp(GuiGraphics gg, Style st, InstrumentMath.Frame f, int ox, int oy, boolean right) {
        // the inner cap: left kinds the right cap, right kinds the left cap; lamp texels x 3..4, y 5..6 of the cap
        int cx = ox + (right ? 3 : TW - 8 + 3), cy = oy + 5;
        rect(gg, cx, cy, cx + 2, cy + 2, 0xFF000000 | f.lampBase);
        rect(gg, cx, cy, cx + 1, cy + 1, 0xFF000000 | f.lampCorner);
        if (f.lampHalo > 0) {
            gg.setColor((float) (f.lampR / 255), (float) (f.lampG / 255), (float) (f.lampB2 / 255), (float) f.lampHalo);
            int hx = ox + (right ? 4 : TW - 4), hy = oy + 6;
            int lr = st.lampHaloRadius;
            gg.blit(HALO, hx - lr, hy - lr, 2 * lr, 2 * lr, 0, 0, 16, 16, 16, 16);
            gg.setColor(1, 1, 1, 1);
        }
    }
}
