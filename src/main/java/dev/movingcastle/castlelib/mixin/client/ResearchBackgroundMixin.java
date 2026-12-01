package dev.movingcastle.castlelib.mixin.client;

import com.leclowndu93150.thaumaturge.api.research.IResearchCategory;
import com.leclowndu93150.thaumaturge.client.screen.research.ThaumonomiconBrowserScreen;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.movingcastle.castlelib.background.ResearchBackdrop;
import dev.movingcastle.castlelib.background.ResearchBackgrounds;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws a registered tab background as one clamped window (see {@link ResearchBackdrop}). Own optional config
 * ({@code castlelib.background.mixins.json}): a renamed shadow field fails the whole mixin, which must never stop the game.
 *
 * <p>Gated on the exact registered background texture, so overlays and host tabs pass through. Composes with per-mod
 * copies of the same shape: the first to run draws and cancels; both compute the same pixels.
 *
 * <p>Watch item: on every Thaumaturge update re-check {@code renderBackgroundLayers(GuiGraphics,int,int)}, the static
 * {@code blitLegacyBackground(GuiGraphics,ResourceLocation,int,int,int,int,float,float,int)} and the fields
 * {@code activeCategory}, {@code screenZoom}, {@code guiBounds*}.
 */
@Mixin(value = ThaumonomiconBrowserScreen.class, remap = false)
public abstract class ResearchBackgroundMixin {
    private static final int S = 4096;

    private static boolean castlelib$ours;
    private static ResourceLocation castlelib$current;
    private static int castlelib$locX;
    private static int castlelib$locY;
    private static float castlelib$zoom = 1.0F;
    private static int castlelib$left;
    private static int castlelib$right;
    private static int castlelib$top;
    private static int castlelib$bottom;

    @Shadow
    private Holder.Reference<IResearchCategory> activeCategory;
    @Shadow
    private float screenZoom;
    @Shadow
    private int guiBoundsLeft;
    @Shadow
    private int guiBoundsTop;
    @Shadow
    private int guiBoundsRight;
    @Shadow
    private int guiBoundsBottom;

    @Inject(method = "renderBackgroundLayers", at = @At("HEAD"), require = 0)
    private void castlelib$store(GuiGraphics g, int locX, int locY, CallbackInfo ci) {
        castlelib$ours = false;
        if (this.activeCategory == null) {
            return;
        }
        ResourceLocation bg = this.activeCategory.value().background();
        if (bg == null || !ResearchBackgrounds.isRegistered(bg)) {
            return;
        }
        castlelib$ours = true;
        castlelib$current = bg;
        castlelib$locX = locX;
        castlelib$locY = locY;
        castlelib$zoom = this.screenZoom;
        castlelib$left = this.guiBoundsLeft;
        castlelib$right = this.guiBoundsRight;
        castlelib$top = this.guiBoundsTop;
        castlelib$bottom = this.guiBoundsBottom;
    }

    @Inject(method = "blitLegacyBackground", at = @At("HEAD"), cancellable = true, require = 0)
    private static void castlelib$one_copy(GuiGraphics g, ResourceLocation texture, int x, int y, int w, int h, float offU, float offV,
                                           int size, CallbackInfo ci) {
        if (!castlelib$ours || !texture.equals(castlelib$current)) {
            return;
        }
        float fw = ResearchBackdrop.span(w, w, h);
        float fh = ResearchBackdrop.span(h, w, h);
        float tx = ResearchBackdrop.pan(castlelib$locX, castlelib$left, castlelib$right, castlelib$zoom);
        float ty = ResearchBackdrop.pan(castlelib$locY, castlelib$top, castlelib$bottom, castlelib$zoom);
        int uW = Math.round(fw * S);
        int vH = Math.round(fh * S);
        float u = tx * (S - uW);
        float v = ty * (S - vH);
        RenderSystem.enableBlend();
        g.blit(texture, x, y, w, h, u, v, uW, vH, S, S);
        ci.cancel();
    }
}
