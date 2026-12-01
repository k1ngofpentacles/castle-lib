package dev.movingcastle.castlelib.mixin.client;

import com.leclowndu93150.thaumaturge.api.research.ResearchConstruct;
import com.leclowndu93150.thaumaturge.client.screen.research.EntryDetailScreen;
import dev.movingcastle.castlelib.client.ConstructDrawContext;
import dev.movingcastle.castlelib.construct.EntityCellSpec;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Creature cells in the research book. The host reads every construct cell as an item id ({@code ResourceLocation.parse}
 * throws on {@code entity:ns:path}), so the resolve hook is required (default {@code require = 1}): a miss must stop the load,
 * not crash the book every frame. Watch item on every Thaumaturge update: {@code resolveConstructCell(String,long)},
 * {@code renderConstructBookmark(GuiGraphics,ResearchConstruct,int,int)}, {@code renderConstructInsert},
 * {@code constructBlocks(ResearchConstruct,long)} and the field {@code visibleConstructLayer}.
 */
@Mixin(value = EntryDetailScreen.class, remap = false)
public abstract class EntryDetailScreenMixin {
    @Shadow
    private int visibleConstructLayer;

    /** An entity cell is no item: the host draws nothing for it; our draw hook draws the creature. */
    @Inject(method = "resolveConstructCell(Ljava/lang/String;J)Lnet/minecraft/world/item/ItemStack;", at = @At("HEAD"), cancellable = true)
    private static void castlelib$resolveEntityCell(String spec, long gameTime, CallbackInfoReturnable<ItemStack> cir) {
        if (EntityCellSpec.isEntityCell(spec)) cir.setReturnValue(ItemStack.EMPTY);
    }

    /** The small bookmark preview: whole construct. */
    @Inject(method = "renderConstructBookmark", at = @At("HEAD"))
    private static void castlelib$bookmarkBegin(GuiGraphics graphics, ResearchConstruct construct, int centerX, int centerY, CallbackInfo ci) {
        ConstructDrawContext.set(construct);
    }

    @Inject(method = "renderConstructBookmark", at = @At("RETURN"))
    private static void castlelib$bookmarkEnd(GuiGraphics graphics, ResearchConstruct construct, int centerX, int centerY, CallbackInfo ci) {
        ConstructDrawContext.clear();
    }

    /** The page: the visible layer is a field of the screen, so it is read here; the construct is set in constructBlocks. */
    @Inject(method = "renderConstructInsert", at = @At("HEAD"))
    private void castlelib$insertBegin(CallbackInfo ci) {
        ConstructDrawContext.setLayer(this.visibleConstructLayer);
    }

    @Inject(method = "renderConstructInsert", at = @At("RETURN"))
    private void castlelib$insertEnd(CallbackInfo ci) {
        ConstructDrawContext.clear();
    }

    /** The page builds its block map here, one call before the preview is drawn (host returns {@code Map<BlockPos,BlockState>}). */
    @Inject(method = "constructBlocks(Lcom/leclowndu93150/thaumaturge/api/research/ResearchConstruct;J)Ljava/util/Map;", at = @At("HEAD"))
    private static void castlelib$pageConstruct(ResearchConstruct construct, long gameTime, CallbackInfoReturnable<?> cir) {
        ConstructDrawContext.setConstruct(construct);
    }
}
