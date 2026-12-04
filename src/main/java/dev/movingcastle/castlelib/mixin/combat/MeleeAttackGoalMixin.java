package dev.movingcastle.castlelib.mixin.combat;

import dev.movingcastle.castlelib.combat.strike.CastleStrikes;
import dev.movingcastle.castlelib.combat.strike.MobStrikes;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mob wind-up (lq-344 S4, design castle-lib-strike-windup section 8): vanilla's {@code MeleeAttackGoal.checkAndPerformAttack(LivingEntity)V}
 * (protected, NeoForm 1.21.1 {@code MeleeAttackGoal.java:150}) swings and calls {@code mob.doHurtTarget} at once when the goal's cooldown
 * is up, the target is in melee range and in sight. For a mob whose entity type a {@code mob_strikes} file names, this wrap keeps the
 * cooldown and the swing and queues the blow instead ({@link CastleStrikes#fromGoal}). {@code ZombieAttackGoal} (zombie, husk, drowned,
 * zombie villager, zombified piglin) extends the goal and does not override the method; the vindicator adds a plain
 * {@code new MeleeAttackGoal(this, 1.0, false)}. A mob with a goal of its own (Warden, Ravager, golems) is never listed, and the gate is
 * the listed type: any other mob returns at the first test. {@code require = 0}: if the target does not apply (another version, another mod
 * on the same method) mobs hit at once, as vanilla (fail closed).
 */
@Mixin(value = MeleeAttackGoal.class, remap = false)
public abstract class MeleeAttackGoalMixin {
    @Shadow
    @Final
    protected PathfinderMob mob;

    @Shadow
    protected abstract boolean canPerformAttack(LivingEntity target);

    @Shadow
    protected abstract void resetAttackCooldown();

    @Inject(method = "checkAndPerformAttack(Lnet/minecraft/world/entity/LivingEntity;)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void castlelib$windUp(LivingEntity target, CallbackInfo ci) {
        if (this.mob.level().isClientSide() || !MobStrikes.listed(this.mob.getType()) || !this.canPerformAttack(target)) {
            return; // not ours, or not time: vanilla does what it does
        }
        if (CastleStrikes.busy(this.mob)) {
            ci.cancel(); // a strike is on its way: no second one, and the cooldown is left as it is
            return;
        }
        if (CastleStrikes.fromGoal(this.mob, target)) {
            this.resetAttackCooldown();
            this.mob.swing(InteractionHand.MAIN_HAND); // until drawn wind-ups exist the swing shows the blow coming (card 5)
            ci.cancel();
        }
    }
}
