package dev.movingcastle.castlelib.mixin.client;

import com.leclowndu93150.thaumaturge.client.render.research.RecipeDisplayWidget;
import dev.movingcastle.castlelib.client.ConstructDrawContext;
import dev.movingcastle.castlelib.client.ConstructEntities;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/**
 * The draw hook: creatures are drawn in the same pose as the blocks, just before the host flushes its batch. {@code require = 0}
 * on purpose: if Thaumaturge changes this method the book page still renders (blocks only, creatures absent) and
 * {@code CastleLibMixinPlugin} reports the miss once at client setup. The handler name {@code castlelib$drawCreatures} is
 * looked for by the plugin; keep in step.
 */
@Mixin(value = RecipeDisplayWidget.class, remap = false)
public abstract class RecipeDisplayWidgetMixin {
    private static final String PRIVATE_PREVIEW =
            "renderBlockPreview(Lnet/minecraft/client/gui/GuiGraphics;FFLjava/util/Map;FFFF[I)V";
    private static final String PUBLIC_PREVIEW =
            "renderBlockPreview(Lnet/minecraft/client/gui/GuiGraphics;FFLjava/util/Map;FFFF)V";

    @Inject(method = PRIVATE_PREVIEW,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;endBatch()V"),
            require = 0)
    private static void castlelib$drawCreatures(GuiGraphics graphics, float centerX, float centerY, Map<BlockPos, BlockState> blocks,
                                                float maxWidth, float maxHeight, float maxScale, float rotation, int[] bounds, CallbackInfo ci) {
        ConstructEntities.draw(graphics);
    }

    /** The preview is done: no later, unrelated block preview may draw this construct's creatures. */
    @Inject(method = PRIVATE_PREVIEW, at = @At("RETURN"), require = 0)
    private static void castlelib$endPrivate(GuiGraphics graphics, float centerX, float centerY, Map<BlockPos, BlockState> blocks,
                                             float maxWidth, float maxHeight, float maxScale, float rotation, int[] bounds, CallbackInfo ci) {
        ConstructDrawContext.clear();
    }

    /** The public overload returns early on an empty map without reaching the private one; clear there too. */
    @Inject(method = PUBLIC_PREVIEW, at = @At("RETURN"), require = 0)
    private static void castlelib$endPublic(GuiGraphics graphics, float centerX, float centerY, Map<BlockPos, BlockState> blocks,
                                            float maxWidth, float maxHeight, float maxScale, float rotation, CallbackInfo ci) {
        ConstructDrawContext.clear();
    }
}
