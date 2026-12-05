package dev.movingcastle.castlelib.mixin.eye;

import dev.movingcastle.castlelib.rig.RigEye;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * lq-440 part C, PROVISIONAL(eye-on-the-neck): the bobber (vanilla FishingHook.java:84-92, {@code getEyeY()} read then {@code moveTo}). TAIL inject
 * on the player constructor: the cast velocity is built from rotation and read no position, so shifting afterwards leaves it unchanged.
 */
@Mixin(FishingHook.class)
public abstract class FishingHookEyeMixin {
    @Inject(method = "<init>(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/Level;II)V", at = @At("TAIL"))
    private void castlelib$eyeShift(Player owner, Level level, int luck, int lure, CallbackInfo ci) {
        RigEye.shiftSpawn((Entity) (Object) this, owner);
    }
}
