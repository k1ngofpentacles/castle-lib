package dev.movingcastle.castlelib.mixin.client.rig;

import dev.movingcastle.castlelib.client.rig.RigHoldModel;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.ItemModelShaper;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * PROVISIONAL(c80-hand-frame) (lq-406 G3b): while {@link RigHoldModel#base()} is set (a forearm-held item drawn in a third-person-hand context,
 * both views), {@code ItemRenderer.getModel} (NeoForge 21.1 :213) answers the shaper's base model and resolves no override, so a blocking
 * shield keeps the carry display and the plate stays strapped to the forearm.
 */
@Mixin(value = ItemRenderer.class, remap = false)
public abstract class ItemRendererBaseModelMixin {
    @Shadow
    @Final
    private ItemModelShaper itemModelShaper;

    @Inject(method = "getModel", at = @At("HEAD"), cancellable = true)
    private void castlelib$baseModel(ItemStack stack, net.minecraft.world.level.Level level, net.minecraft.world.entity.LivingEntity entity, int seed,
                                     CallbackInfoReturnable<BakedModel> cir) {
        if (RigHoldModel.base()) cir.setReturnValue(this.itemModelShaper.getItemModel(stack));
    }
}
