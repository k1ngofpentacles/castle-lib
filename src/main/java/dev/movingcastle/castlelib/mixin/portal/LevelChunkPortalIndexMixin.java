package dev.movingcastle.castlelib.mixin.portal;

import dev.movingcastle.castlelib.portal.core.PortalIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps the portal index current: after a chunk write that changed a block (the old state is returned non-null), tells the
 * index. Names no Sable type; {@link PortalIndex#onBlockChanged} returns at once unless the index is active. The plugin
 * applies this mixin only with Sable present and records that it applied; if it did not, the detector uses the upstream search.
 */
@Mixin(value = LevelChunk.class, remap = false)
public abstract class LevelChunkPortalIndexMixin {
    /** Handler name; keep in step with {@code CastleLibMixinPlugin}. */
    @Inject(method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("RETURN"), require = 0)
    private void castlelib$portalIndex(BlockPos pos, BlockState state, boolean isMoving, CallbackInfoReturnable<BlockState> cir) {
        BlockState old = cir.getReturnValue();
        if (old == null) return;
        if (((LevelChunk) (Object) this).getLevel() instanceof ServerLevel level) {
            PortalIndex.onBlockChanged(level, pos, old, state);
        }
    }
}
