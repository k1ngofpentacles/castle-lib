package dev.movingcastle.castlelib.combat.strike;

import javax.annotation.Nullable;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/**
 * The public entry for a mob's wind-up (lq-344 S4; design castle-lib-strike-windup section 8): a goal of ours or of another mod
 * that strikes a target calls {@link #windUp} instead of hurting it at once. The blow lands {@code ticks} ticks later through
 * the same checks and cancels as a player's strike; a hit that stuns the mob during the load, a stagger or its death cancels
 * it (a mob has no feint, item use, dodge or refusal). Interstice's {@code EscortLungeGoal} (15 ticks) moving onto it is
 * Interstice's share.
 *
 * <p>Vanilla's {@code MeleeAttackGoal} (and so a zombie, a husk, a drowned, a zombie villager, a zombified piglin, a vindicator)
 * is wrapped by a mixin for the types a {@code mob_strikes} file names; piglins and piglin brutes strike from a brain behaviour
 * ({@code MeleeAttack.create}), not a goal, and are not wrapped (see the S4 notes).
 */
public final class CastleStrikes {
    /** What happens at the landing, after every check passed. */
    @FunctionalInterface
    public interface Landing {
        void land(Mob mob, LivingEntity target);
    }

    private CastleStrikes() {
    }

    /**
     * Winds up a blow of {@code mob} at {@code target}: the {@code strike} signal now (duration {@code ticks}), {@code landing}
     * at the due tick. {@code landing} null: {@code mob.doHurtTarget(target)}. The hold (the shortest stun that interrupts)
     * and the steer limit come from the mob's {@code mob_strikes} file and held weapon when it is listed; a mob no file names has
     * hold 0 (any stun interrupts) and no steer limit. Server side.
     *
     * @return true when the library took the blow (do not strike now); false when the caller strikes at once (the mode is not
     *         {@code players_and_mobs}, the mob is stunned or staggered, a strike is already queued for it, or {@code ticks} is
     *         0 or less)
     */
    public static boolean windUp(Mob mob, LivingEntity target, int ticks, @Nullable Landing landing) {
        MobStrikes.Entry file = MobStrikes.entry(mob.getType());
        MobStrikes.Spec listed = MobStrikes.specFor(mob, file);
        MobStrikes.Spec spec = file == null ? new MobStrikes.Spec(ticks, 0, 0, 0.0) : new MobStrikes.Spec(ticks, listed.delivery(), listed.hold(), listed.trackDeg());
        return Strikes.windUpMob(mob, target, spec, landing);
    }

    /** True while a strike is queued for the mob (a goal that winds up itself waits for it to clear). */
    public static boolean busy(LivingEntity mob) {
        return Strikes.busy(mob);
    }

    /**
     * The mixin's entry: the listed mob's own melee goal calls it at the moment it would hit. Returns true when the blow is queued
     * (the goal then keeps its cooldown and swings, and does not hurt now).
     */
    public static boolean fromGoal(Mob mob, LivingEntity target) {
        MobStrikes.Entry file = MobStrikes.entry(mob.getType());
        if (file == null) {
            return false;
        }
        return Strikes.windUpMob(mob, target, MobStrikes.specFor(mob, file), null);
    }
}
