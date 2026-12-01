package dev.movingcastle.castlelib.mixin.fixes;

import dev.movingcastle.castlelib.fixes.CastleLibFixes;
import dev.movingcastle.castlelib.fixes.GolemPressScope;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Marks the span of the golem press's take (the only caller of {@code takeFromNeighboursOrPlayer}) on this thread, so
 * {@link GolemPressItemMatchMixin} can refuse tag-sharing look-alikes only inside it.
 */
@Mixin(targets = "com.leclowndu93150.thaumaturge.api.items.InvHelper", remap = false)
public abstract class GolemPressExactItemsMixin {
    @Inject(method = "takeFromNeighboursOrPlayer", at = @At("HEAD"), require = 0)
    private static void castlelib$pressEnter(Level level, BlockPos pos, Player player, boolean simulate, ItemStack[] wanted,
                                             CallbackInfoReturnable<Boolean> cir) {
        if (CastleLibFixes.on(CastleLibFixes.Fix.GOLEM_PRESS_EXACT_ITEMS)) GolemPressScope.enter();
        else GolemPressScope.exit();
    }

    @Inject(method = "takeFromNeighboursOrPlayer", at = @At("RETURN"), require = 0)
    private static void castlelib$pressExit(Level level, BlockPos pos, Player player, boolean simulate, ItemStack[] wanted,
                                            CallbackInfoReturnable<Boolean> cir) {
        GolemPressScope.exit();
    }
}
