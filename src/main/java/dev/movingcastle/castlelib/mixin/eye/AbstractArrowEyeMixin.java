package dev.movingcastle.castlelib.mixin.eye;

import dev.movingcastle.castlelib.rig.RigEye;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * lq-440 part C, PROVISIONAL(eye-on-the-neck): arrows, tridents (vanilla AbstractArrow.java:110-115, spawn {@code getEyeY() - 0.1F}) leave from the moved
 * eye when a player threw them. A TAIL inject on the owner constructor (the eye read is inside a {@code this(...)} argument, x and z move too, so a
 * wrap on the y read alone is not enough): {@link RigEye#shiftSpawn} adds the shift to position and old position. Velocity stays on rotation.
 */
@Mixin(AbstractArrow.class)
public abstract class AbstractArrowEyeMixin {
    @Inject(method = "<init>(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)V",
            at = @At("TAIL"))
    private void castlelib$eyeShift(EntityType<?> type, LivingEntity owner, Level level, ItemStack pickup, ItemStack weapon, CallbackInfo ci) {
        RigEye.shiftSpawn((Entity) (Object) this, owner);
    }
}
