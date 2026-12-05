package dev.movingcastle.castlelib.mixin.eye;

import dev.movingcastle.castlelib.rig.RigEye;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * lq-440 part C, PROVISIONAL(eye-on-the-neck): snowball, egg, pearl, potion, xp bottle (vanilla ThrowableProjectile.java:19-21, spawn
 * {@code getEyeY() - 0.1F}). TAIL inject on the owner constructor, same reason and helper as {@link AbstractArrowEyeMixin}.
 */
@Mixin(ThrowableProjectile.class)
public abstract class ThrowableProjectileEyeMixin {
    @Inject(method = "<init>(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;)V", at = @At("TAIL"))
    private void castlelib$eyeShift(EntityType<?> type, LivingEntity owner, Level level, CallbackInfo ci) {
        RigEye.shiftSpawn((Entity) (Object) this, owner);
    }
}
