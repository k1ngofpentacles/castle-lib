package dev.movingcastle.castlelib.mixin.fixes;

import com.leclowndu93150.thaumaturge.content.entity.EntityFluxRift;
import com.leclowndu93150.thaumaturge.content.warding.WardHandler;
import com.llamalad7.mixinextras.sugar.Local;
import dev.movingcastle.castlelib.fixes.CastleLibFixes;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A flux rift's sweep no longer erases a warded block (Thaumaturge 1.1.1 checks only air and unbreakable). */
@Mixin(targets = "com.leclowndu93150.thaumaturge.content.entity.RiftSegmentSweep", remap = false)
public abstract class RiftRespectsWardsMixin {
    @Inject(method = "eraseBlockAlong",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;destroyBlock(Lnet/minecraft/core/BlockPos;Z)Z", remap = false),
            cancellable = true, require = 0)
    private void castlelib$spareWards(ServerLevel level, EntityFluxRift rift, Vec3 start, Vec3 end, CallbackInfo ci,
            @Local BlockPos pos) {
        if (!CastleLibFixes.on(CastleLibFixes.Fix.RIFT_RESPECTS_WARDS)) return;
        if (WardHandler.isWarded(level, pos)) ci.cancel();
    }
}
