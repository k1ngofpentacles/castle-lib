package dev.movingcastle.castlelib.mixin.combat;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.movingcastle.castlelib.combat.strike.CastleStrikes;
import dev.movingcastle.castlelib.combat.strike.MobStrikes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.behavior.MeleeAttack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Mob wind-up for brain-driven monsters (lq-344 S4 fix 1; the piglin and the piglin brute, user card 5): the behaviour
 * {@code MeleeAttack.create(int)} runs {@code mob.swing(MAIN_HAND)} then {@code mob.doHurtTarget(target)} in one synthetic lambda,
 * {@code lambda$create$0(BehaviorBuilder$Instance, MemoryAccessor x4, int, ServerLevel, Mob, long)Z} (javap on the NeoForm 1.21.1 jar). This
 * wraps that one {@code doHurtTarget} call: for a type a {@code mob_strikes} file names, the blow is queued on the same {@link CastleStrikes}
 * path as the goal's; the swing and the attack-cooldown memory the lambda sets afterwards stay vanilla's. {@code require = 0}: if it does
 * not apply, {@code Strikes} logs one line at server start and piglins stay instant (fail closed).
 */
@Mixin(value = MeleeAttack.class, remap = false)
public abstract class MeleeAttackBrainMixin {
    @WrapOperation(method = "lambda$create$0(Lnet/minecraft/world/entity/ai/behavior/declarative/BehaviorBuilder$Instance;"
            + "Lnet/minecraft/world/entity/ai/behavior/declarative/MemoryAccessor;Lnet/minecraft/world/entity/ai/behavior/declarative/MemoryAccessor;"
            + "Lnet/minecraft/world/entity/ai/behavior/declarative/MemoryAccessor;Lnet/minecraft/world/entity/ai/behavior/declarative/MemoryAccessor;"
            + "ILnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;J)Z", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Mob;doHurtTarget(Lnet/minecraft/world/entity/Entity;)Z"))
    private static boolean castlelib$brainWrap(Mob mob, Entity target, Operation<Boolean> original) {
        if (!mob.level().isClientSide() && target instanceof LivingEntity living && MobStrikes.listed(mob.getType())) {
            if (CastleStrikes.busy(mob) || CastleStrikes.fromGoal(mob, living)) {
                return true; // queued (or one is already on its way): no blow now
            }
        }
        return original.call(mob, target);
    }
}
