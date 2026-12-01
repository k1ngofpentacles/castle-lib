package dev.movingcastle.castlelib.mixin.fixes;

import com.leclowndu93150.thaumaturge.api.aspect.IAspect;
import com.leclowndu93150.thaumaturge.content.wands.WandVisHelper;
import dev.movingcastle.castlelib.fixes.CastleLibFixes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The vis amulet no longer drains aura into a wand primal that has under one whole vis (100 centivis) of room: the host's
 * {@code addVis} accepts whole vis only, so it took the aura and stored nothing. Item targets are untouched.
 * The record's private fields are shadowed (a mixin class cannot call the record accessors it does not declare).
 */
@Mixin(targets = "com.leclowndu93150.thaumaturge.content.equipment.bauble.AmuletVisItem$RechargeTarget", remap = false)
public abstract class AmuletWholeVisMixin {
    @Shadow
    @Final
    private ItemStack stack;
    @Shadow
    @Final
    private ResourceKey<IAspect> wandAspect;

    @Inject(method = "recharge", at = @At("HEAD"), cancellable = true, require = 0)
    private void castlelib$wholeVisOnly(Player player, CallbackInfoReturnable<Boolean> cir) {
        if (!CastleLibFixes.on(CastleLibFixes.Fix.AMULET_WHOLE_VIS_RECHARGE)) return;
        if (this.wandAspect == null) return;
        if (WandVisHelper.getMaxVis(this.stack) - WandVisHelper.getVis(this.stack, this.wandAspect) < 100) cir.setReturnValue(false);
    }
}
