package dev.movingcastle.castlelib.mixin.client;

import com.leclowndu93150.thaumaturge.api.research.ResearchConstruct;
import dev.movingcastle.castlelib.client.ConstructDrawContext;
import dev.movingcastle.castlelib.client.ConstructEntities;
import dev.movingcastle.castlelib.construct.EntityCellSpec;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Creature cells in the JEI construct page. Targeted by name: the class only loads with JEI, and the plugin
 * ({@code CastleLibMixinPlugin.shouldApplyMixin}) applies this mixin only when JEI is installed. No JEI type appears in any
 * descriptor here. The resolve hooks are required (a miss would crash the JEI page).
 */
@Mixin(targets = "com.leclowndu93150.thaumaturge.compat.jei.category.ResearchConstructCategory", remap = false)
public abstract class ResearchConstructCategoryMixin {
    @Inject(method = "resolveCell(Ljava/lang/String;)Lnet/minecraft/world/item/ItemStack;", at = @At("HEAD"), cancellable = true)
    private static void castlelib$resolveEntityCell(String spec, CallbackInfoReturnable<ItemStack> cir) {
        if (EntityCellSpec.isEntityCell(spec)) cir.setReturnValue(ItemStack.EMPTY);
    }

    /** The materials list: the creature's spawn egg when it has one. */
    @Inject(method = "constructMaterials(Ljava/lang/String;)Ljava/util/List;", at = @At("HEAD"), cancellable = true)
    private static void castlelib$materials(String spec, CallbackInfoReturnable<List<ItemStack>> cir) {
        if (EntityCellSpec.isEntityCell(spec)) cir.setReturnValue(ConstructEntities.materials(spec));
    }

    /** The category builds its block map here, one call before the preview is drawn. */
    @Inject(method = "constructBlocks(Lcom/leclowndu93150/thaumaturge/api/research/ResearchConstruct;)Ljava/util/Map;", at = @At("HEAD"))
    private static void castlelib$construct(ResearchConstruct construct, CallbackInfoReturnable<?> cir) {
        ConstructDrawContext.set(construct);
    }
}
