package dev.movingcastle.castlelib.mixin.eye;

import dev.movingcastle.castlelib.rig.RigEye;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * lq-440 part C, PROVISIONAL(eye-on-the-neck): the crossbow firework (vanilla CrossbowItem.java:162-164, {@code getEyeY() - 0.15F} inside a constructor
 * call). RETURN inject on {@code createProjectile}: only a {@link FireworkRocketEntity} is shifted (arrows come through the AbstractArrow constructor,
 * already shifted, and must not be shifted twice).
 */
@Mixin(CrossbowItem.class)
public abstract class CrossbowFireworkEyeMixin {
    @Inject(method = "createProjectile(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/entity/projectile/Projectile;",
            at = @At("RETURN"))
    private void castlelib$eyeShift(Level level, LivingEntity shooter, ItemStack weapon, ItemStack ammo, boolean crit, CallbackInfoReturnable<Projectile> cir) {
        if (cir.getReturnValue() instanceof FireworkRocketEntity rocket) {
            RigEye.shiftSpawn(rocket, shooter);
        }
    }
}
