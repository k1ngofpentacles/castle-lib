package dev.movingcastle.castlelib.mixin.eye;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.movingcastle.castlelib.rig.RigEye;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * lq-440 part B, PROVISIONAL(eye-on-the-neck): Thaumaturge's scan ray (host ScanRaycastHelper.performRaycast(Player, Fluid), one
 * {@code player.getEyePosition()} read) starts at {@link RigEye#eyePosition}. {@code require = 0}: soft, a different host build leaves the scan on
 * vanilla's eye. Common code in the host (the helper has no client class); the Thaumometer calls it from the client and the server.
 */
@Mixin(targets = "com.leclowndu93150.thaumaturge.content.research.scan.ScanRaycastHelper", remap = false)
public abstract class ScanRaycastEyeMixin {
    @WrapOperation(method = "performRaycast(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/ClipContext$Fluid;)Lnet/minecraft/world/phys/HitResult;", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getEyePosition()Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 castlelib$scanEye(Player player, Operation<Vec3> original) {
        return RigEye.eyePosition(player, 1.0F);
    }
}
