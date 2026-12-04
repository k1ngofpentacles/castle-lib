package dev.movingcastle.castlelib.combat.strike;

import javax.annotation.Nullable;

import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.ItemAbilities;

/**
 * Which blow a strike is (lq-344 S3a): the low 3 bits of the {@code strike} and {@code strike_land} signal arguments, with
 * the side in bit 3 ({@code arg = variant | side << 3}, 0..15). Pure: no client classes, so the attacker's client (S3b)
 * calls the same {@link #of(Player, Entity)} the server does.
 *
 * <p>Precedence: guard_break first, then vanilla's own tests, which exclude each other ({@code Player.attack}, NeoForm
 * 1.21.1 :1183): sprint is {@code charged && sprinting} (:1207); crit is charged, falling, airborne, not climbing, not in
 * water, not blind, not a passenger, not sprinting, against a living target (:1216-1224); sweep is charged, not crit, not
 * sprint, on the ground and walking slower than the speed attribute, with an item that can sweep (:1236-1239). Guard break
 * is NeoForge's {@code ItemStack.canDisableShield} against a blocking target ({@code Player.blockUsingShield} :925-929,
 * {@code LivingEntity.canDisableShield} :3642).
 */
public final class StrikeVariant {
    public static final int PLAIN = 0;
    public static final int CRIT = 1;
    public static final int SPRINT = 2;
    public static final int SWEEP = 3;
    public static final int GUARD_BREAK = 4;
    /** The landing only: any failed landing check. */
    public static final int MISS = 5;
    /** A mace smash: the moveset has a smash tier and vanilla's smash test holds ({@code HitTiers.smashes}). Beats crit. */
    public static final int SMASH = 6;

    /** Bit position of the side in an argument. */
    public static final int SIDE_SHIFT = 3;
    private static final int VARIANT_MASK = 0b111;

    private StrikeVariant() {
    }

    /** {@code variant | side << 3}; the side is 0 or 1. */
    public static int arg(int variant, int side) {
        return (variant & VARIANT_MASK) | ((side & 1) << SIDE_SHIFT);
    }

    public static int variantOf(int arg) {
        return arg & VARIANT_MASK;
    }

    public static int sideOf(int arg) {
        return (arg >> SIDE_SHIFT) & 1;
    }

    /**
     * The variant from the five inputs. {@code critConditions}: everything vanilla's crit test needs except the charge and
     * the sprint (falling, airborne, not climbing, not in water, not blind, not a passenger, a living target);
     * {@code sweepConditions}: on the ground, the small-walk rule and an item that can sweep.
     */
    public static int of(boolean charged, boolean sprinting, boolean critConditions, boolean sweepConditions, boolean guardBreak) {
        return of(charged, sprinting, critConditions, sweepConditions, guardBreak, false);
    }

    /** As above with {@code smash}: precedence guard_break, smash, crit, sprint, sweep, plain. */
    public static int of(boolean charged, boolean sprinting, boolean critConditions, boolean sweepConditions, boolean guardBreak,
                         boolean smash) {
        if (guardBreak) {
            return GUARD_BREAK;
        }
        if (smash) {
            return SMASH;
        }
        boolean sprint = charged && sprinting;
        boolean crit = charged && critConditions && !sprinting;
        if (crit) {
            return CRIT;
        }
        if (sprint) {
            return SPRINT;
        }
        if (charged && sweepConditions) {
            return SWEEP;
        }
        return PLAIN;
    }

    /** The variant the player's blow would be now against {@code target} (null at nothing). Reads, never changes, anything. */
    public static int of(Player player, @Nullable Entity target) {
        return of(charged(player), player.isSprinting(), critConditions(player, target), sweepConditions(player), guardBreak(player, target),
                dev.movingcastle.castlelib.combat.hitstun.HitTiers.smashClick(player));
    }

    /** Vanilla's {@code getAttackStrengthScale(0.5F) > 0.9F}. */
    public static boolean charged(Player player) {
        return player.getAttackStrengthScale(0.5F) > 0.9F;
    }

    public static boolean critConditions(Player player, @Nullable Entity target) {
        return target instanceof LivingEntity && airCritConditions(player);
    }

    /** {@link #critConditions} without the target: the player's own state (a jumping swing at nothing, lq-398). */
    public static boolean airCritConditions(Player player) {
        return player.fallDistance > 0.0F
                && !player.onGround()
                && !player.onClimbable()
                && !player.isInWater()
                && !player.hasEffect(MobEffects.BLINDNESS)
                && !player.isPassenger();
    }

    public static boolean sweepConditions(Player player) {
        double walked = player.walkDist - player.walkDistO;
        return player.onGround()
                && walked < (double) player.getSpeed()
                && player.getMainHandItem().canPerformAction(ItemAbilities.SWORD_SWEEP);
    }

    /** The target is blocking and the main-hand item can disable its shield. */
    public static boolean guardBreak(Player player, @Nullable Entity target) {
        return target instanceof LivingEntity living
                && living.isBlocking()
                && player.getMainHandItem().canDisableShield(living.getUseItem(), living, player);
    }
}
