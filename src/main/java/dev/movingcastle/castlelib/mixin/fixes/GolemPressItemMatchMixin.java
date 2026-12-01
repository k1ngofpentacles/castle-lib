package dev.movingcastle.castlelib.mixin.fixes;

import dev.movingcastle.castlelib.fixes.GolemPressScope;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Inside a golem press take, two stacks of different items never match (same item: the host's own rules). */
@Mixin(targets = "com.leclowndu93150.thaumaturge.api.items.ItemMatch", remap = false)
public abstract class GolemPressItemMatchMixin {
    @Inject(method = "test", at = @At("HEAD"), cancellable = true, require = 0)
    private void castlelib$sameItemOnly(ItemStack reference, ItemStack candidate, CallbackInfoReturnable<Boolean> cir) {
        if (GolemPressScope.active() && candidate.getItem() != reference.getItem()) cir.setReturnValue(false);
    }
}
