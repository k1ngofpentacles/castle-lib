package dev.movingcastle.castlelib.mixin.sable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Sable never loads a chunk on the spot, part 2 (USER decisions.md:913, "unknown is not loaded";
 * {@code docs/scouting/sable-triage-2026-12-05.md} 4.1, 5c). {@code RapierPhysicsPipeline.handleBlockChange} (jar-in-jar
 * sable_rapier 2.0.6) re-uploads the six neighbour voxels of every changed block, reading each neighbour with
 * {@code ServerLevel.getBlockState} (offset 103): a blocking chunk load when the neighbour is across an unloaded edge.
 * <ul>
 *   <li>a: that read returns air when the neighbour's chunk is not FULL, so nothing loads (the value is dropped by b).</li>
 *   <li>b: {@code Rapier3D.changeBlock} for a neighbour (ordinal 0, offset 158) is skipped when its chunk is not FULL. Ordinal 1
 *       (the changed block itself, offset 227) is untouched.</li>
 * </ul>
 * Why skip and not write air: air is right only for the neighbour CLASSIFICATION (it only adds faces, see
 * {@link SableLevelAcceleratorMixin}). Writing an air voxel INTO the unloaded chunk would assert something we do not know and
 * could remove collision. Rapier holds sections only for loaded chunks (handleChunkSectionAddition adds the chunk on load,
 * handleChunkSectionRemoval removes it), so a skipped voxel is uploaded whole when its chunk loads.
 */
@Mixin(targets = "dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline", remap = false)
public abstract class SableRapierBlockChangeMixin {
    private static final Logger castlelib$LOGGER = LoggerFactory.getLogger("castlelib");
    private static final AtomicBoolean castlelib$LOGGED = new AtomicBoolean();

    @Shadow
    private ServerLevel level;

    @WrapOperation(method = "handleBlockChange", remap = false,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState castlelib$noBlockingNeighbourRead(ServerLevel instance, BlockPos pos, Operation<BlockState> original) {
        if (castlelib$LOGGED.compareAndSet(false, true)) {
            castlelib$LOGGER.info("[castlelib] Sable rapier block-change guard: first call reached (applied)");
        }
        if (castlelib$unloaded(instance, pos.getX(), pos.getZ())) {
            return Blocks.AIR.defaultBlockState();
        }
        return original.call(instance, pos);
    }

    /**
     * True only on the server thread when the chunk is not FULL. {@code getChunkNow} answers null on any other thread
     * (ServerChunkCache.java:173-176), which would skip loaded neighbours and leave their faces stale. Off the server thread
     * Sable is left as it is: the hang the triage found (sable-triage-2026-12-05.md section 3, 4.1) is on the server thread.
     */
    private static boolean castlelib$unloaded(ServerLevel level, int x, int z) {
        return level.getServer().isSameThread() && level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null;
    }

    @WrapOperation(method = "handleBlockChange", remap = false,
            at = @At(value = "INVOKE", target = "Ldev/ryanhcode/sable/physics/impl/rapier/Rapier3D;changeBlock(JIIII)V", ordinal = 0))
    private void castlelib$skipUnloadedNeighbour(long scene, int x, int y, int z, int packed, Operation<Void> original) {
        if (castlelib$unloaded(this.level, x, z)) {
            return;
        }
        original.call(scene, x, y, z, packed);
    }
}
