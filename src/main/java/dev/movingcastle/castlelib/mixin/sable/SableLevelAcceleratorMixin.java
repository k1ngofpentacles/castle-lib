package dev.movingcastle.castlelib.mixin.sable;

import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sable never loads a chunk on the spot (USER decisions.md:913; {@code docs/scouting/sable-triage-2026-12-05.md} 4.1, 5a, 5c).
 * Every server block change reaches Sable's physics pipeline, whose voxel classification reads the neighbours across a chunk
 * edge through {@code LevelAccelerator.getChunk}; on the server {@code grabChunkFast} falls back to {@code Level.getChunk(x, z)}
 * (jar 2.0.6, offset 84, the second such call) when the chunk's full future is not ready: a blocking load on the server thread.
 * Here that fallback returns the chunk if it is FULL by now ({@code getChunkNow}, which also covers a chunk mid-load), else a
 * placeholder empty chunk: its blocks read as air and its fluids as empty.
 *
 * <p>Why air is safe: {@code VoxelNeighborhoodState.getState} calls a voxel INTERIOR only when both neighbours on every axis are
 * solid full blocks, so an air neighbour can only turn an INTERIOR voxel into a FACE/EDGE/CORNER one, which keeps a collision
 * face. Read as solid, the neighbour could drop a face and let a ship pass into terrain. Air only adds faces.
 *
 * <p>The client branch (offset 16) is left alone: the client chunk cache never loads anything on the spot.
 * The placeholder is never kept: {@code getChunk(II)} stores its result in {@code cachedChunkObj}; the second injection clears
 * that when the result is the placeholder, so the next read asks again once the chunk is there. Sable's jar is untouched.
 */
@Mixin(targets = "dev.ryanhcode.sable.util.LevelAccelerator", remap = false)
public abstract class SableLevelAcceleratorMixin {
    @Shadow
    private LevelChunk cachedChunkObj;

    @Redirect(method = "grabChunkFast(IIJ)Lnet/minecraft/world/level/chunk/LevelChunk;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getChunk(II)Lnet/minecraft/world/level/chunk/LevelChunk;", ordinal = 1),
            remap = false)
    private LevelChunk castlelib$noBlockingLoad(Level level, int chunkX, int chunkZ) {
        if (level.getChunkSource() instanceof ServerChunkCache cache) {
            LevelChunk now = cache.getChunkNow(chunkX, chunkZ);
            if (now != null) {
                return now;
            }
        }
        return castlelib$placeholder(level);
    }

    @Inject(method = "getChunk(II)Lnet/minecraft/world/level/chunk/LevelChunk;", at = @At("RETURN"), remap = false)
    private void castlelib$dontKeepPlaceholder(int chunkX, int chunkZ, CallbackInfoReturnable<LevelChunk> cir) {
        if (cir.getReturnValue() instanceof EmptyLevelChunk) {
            this.cachedChunkObj = null;
        }
    }

    /** The placeholder lives in {@code compat.sable.SablePlaceholders}, which drops it when the server stops (no level kept alive). */
    private static EmptyLevelChunk castlelib$placeholder(Level level) {
        return dev.movingcastle.castlelib.compat.sable.SablePlaceholders.get(level);
    }
}
