package dev.movingcastle.castlelib.mixin.fixes;

import dev.movingcastle.castlelib.fixes.CastleLibFixes;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A node sitting on an advanced stabilizer (lock 2) no longer decays. The host slows refill under the lock but its
 * {@code handleDecay} has no lock check, so a drained aspect was still removed from the base every 1200 ticks until the
 * node was depleted. The host returns its {@code change} argument unchanged when it decides not to decay this tick
 * ({@code if (this.count % 1200 != 0) { return change; }}), so the same value is returned here.
 * The shadowed {@code lock} field: if a Thaumaturge update renames it, this config (non-required) is skipped.
 */
@Mixin(targets = "com.leclowndu93150.thaumaturge.content.aura.node.BlockEntityNode", remap = false)
public abstract class StabilizedNodeNoDecayMixin {
    @Shadow
    private int lock;

    @Inject(method = "handleDecay", at = @At("HEAD"), cancellable = true, require = 0)
    private void castlelib$noDecayUnderLock(ServerLevel level, BlockPos pos, boolean change, CallbackInfoReturnable<Boolean> cir) {
        if (!CastleLibFixes.on(CastleLibFixes.Fix.STABILIZED_NODES_DO_NOT_DECAY)) return;
        if (this.lock == 2) cir.setReturnValue(change);
    }
}
