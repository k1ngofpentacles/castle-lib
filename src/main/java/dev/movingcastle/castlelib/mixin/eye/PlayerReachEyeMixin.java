package dev.movingcastle.castlelib.mixin.eye;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.movingcastle.castlelib.rig.RigEye;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * lq-440 part B, PROVISIONAL(eye-on-the-neck): the reach gates measure from {@link RigEye#eyePosition}. Vanilla Player.java:2220-2231 reads
 * {@code getEyePosition()} in both {@code canInteractWithEntity(AABB, double)} and {@code canInteractWithBlock(BlockPos, double)}; the server calls
 * them from handleInteract, handleUseItemOn and handleBlockBreakAction (the buffer stays the caller's 1.0). Common code: the client calls the same
 * methods, so both sides measure from the same point. {@code Entity.getEyePosition} itself is untouched.
 */
@Mixin(value = Player.class, remap = false)
public abstract class PlayerReachEyeMixin {
    @WrapOperation(method = "canInteractWithEntity(Lnet/minecraft/world/phys/AABB;D)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getEyePosition()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 castlelib$entityGateEye(Player self, Operation<Vec3> original) {
        return RigEye.eyePosition(self, 1.0F);
    }

    @WrapOperation(method = "canInteractWithBlock(Lnet/minecraft/core/BlockPos;D)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getEyePosition()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 castlelib$blockGateEye(Player self, Operation<Vec3> original) {
        return RigEye.eyePosition(self, 1.0F);
    }
}
