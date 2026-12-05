package dev.movingcastle.castlelib.mixin.eye;

import com.leclowndu93150.thaumaturge.api.spell.cast.SpellTarget;
import dev.movingcastle.castlelib.rig.RigEye;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * lq-440 part C, PROVISIONAL(eye-on-the-neck): Thaumaturge casts by a player start at the moved eye. Host {@code SpellTarget.wandOrigin(Player, hand)}
 * (host :36-39, {@code getEyePosition()}) and {@code origin(LivingEntity)} (host :31-34, position + eyeHeight - 0.1) get {@link RigEye#eyeShift}
 * added to the returned position (the hit location too); the direction is kept. {@code visualWandOrigin} (visual only) and {@code originTowards}
 * (mobs; it reads {@code origin}, shifted only when the caster is a player) stay. {@code require = 0}: soft, as {@link ScanRaycastEyeMixin}.
 */
@Mixin(value = SpellTarget.class, remap = false)
public abstract class SpellTargetEyeMixin {
    @Inject(method = "wandOrigin(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lcom/leclowndu93150/thaumaturge/api/spell/cast/SpellTarget;",
            at = @At("RETURN"), cancellable = true, require = 0)
    private static void castlelib$wandEye(Player caster, InteractionHand hand, CallbackInfoReturnable<SpellTarget> cir) {
        cir.setReturnValue(castlelib$shift(cir.getReturnValue(), caster, caster));
    }

    @Inject(method = "origin(Lnet/minecraft/world/entity/LivingEntity;)Lcom/leclowndu93150/thaumaturge/api/spell/cast/SpellTarget;",
            at = @At("RETURN"), cancellable = true, require = 0)
    private static void castlelib$originEye(LivingEntity caster, CallbackInfoReturnable<SpellTarget> cir) {
        if (caster instanceof Player player) {
            cir.setReturnValue(castlelib$shift(cir.getReturnValue(), caster, player));
        }
    }

    private static SpellTarget castlelib$shift(SpellTarget t, LivingEntity caster, Player player) {
        Vec3 d = RigEye.eyeShift(player, 1.0F);
        if (d.x == 0.0 && d.y == 0.0 && d.z == 0.0) return t;
        Vec3 pos = t.position().add(d);
        return new SpellTarget(new EntityHitResult(caster, pos), pos, t.direction());
    }
}
