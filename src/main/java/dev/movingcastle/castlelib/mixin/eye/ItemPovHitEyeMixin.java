package dev.movingcastle.castlelib.mixin.eye;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.movingcastle.castlelib.rig.RigEye;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * lq-440 part B, PROVISIONAL(eye-on-the-neck): {@code Item.getPlayerPOVHitResult} (vanilla Item.java:311-315; buckets, boats, bottles and other items
 * that aim with the crosshair) starts its ray at {@link RigEye#eyePosition}. Common: server and client both call it.
 */
@Mixin(value = Item.class, remap = false)
public abstract class ItemPovHitEyeMixin {
    @WrapOperation(method = "getPlayerPOVHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/ClipContext$Fluid;)Lnet/minecraft/world/phys/BlockHitResult;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getEyePosition()Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 castlelib$povEye(Player player, Operation<Vec3> original) {
        return RigEye.eyePosition(player, 1.0F);
    }
}
