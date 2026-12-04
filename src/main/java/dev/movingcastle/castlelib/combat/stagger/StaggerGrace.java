package dev.movingcastle.castlelib.combat.stagger;

import dev.movingcastle.castlelib.combat.poise.Poise;
import dev.movingcastle.castlelib.combat.hitstun.HitstunRules;
import dev.movingcastle.castlelib.combat.hitstun.StunProfile;
import dev.movingcastle.castlelib.combat.poise.PoiseData;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * The stagger length and what follows a stagger, in one place. Hitstun council answer H-4 ({@code USER} 2026-12-01)
 * replaced P5's provisional grace (no new stagger for 40 ticks): after a stagger the entity has 40 ticks of
 * <em>flinch-only immunity</em> (no hitstun; damage and poise still land, so a new stagger is possible once poise empties
 * again). One field, {@code stagger_immunity} in the {@code hitstun} block of the poise data, x the entry's
 * {@code stagger_resist.grace_mult}.
 */
public final class StaggerGrace {
    /** The no-flinch time after a stagger is this many times its length (USER decisions.md:706, changes H-4). */
    public static final double IMMUNITY_PER_LENGTH = 2.0;

    private StaggerGrace() {
    }

    /** The stagger length for {@code target} at chain step 0 (the full stagger). */
    public static int staggerTicks(LivingEntity target) {
        return staggerTicks(target, 0, 0);
    }

    /** The stagger length at chain step {@code step}, weight 0. See {@link #staggerTicks(LivingEntity, int, int)}. */
    public static int staggerTicks(LivingEntity target, int step) {
        return staggerTicks(target, step, 0);
    }

    /**
     * The stagger length in one place (design 15.8): {@code round(20 x regression^m')}, {@code m' = max(0, step - weight)}.
     * Returns 0 for a shrug (a length under {@code chain_shrug_below}). With {@code chain_enabled} false, or for a body the
     * chain does not apply to ({@link #chains}), the full {@link Poise#STAGGER_TICKS} every time.
     */
    public static int staggerTicks(LivingEntity target, int step, int weight) {
        HitstunRules.ChainRules rules = PoiseData.chainRules();
        if (!chains(target)) {
            return Poise.STAGGER_TICKS;
        }
        int length = chainLength(step, weight);
        return length < rules.shrugBelow() ? 0 : length;
    }

    /**
     * The stagger length at chain step {@code step} for a hit of the weapon {@code profile} at {@code rhythm} (lq-393a, design
     * combat-martial-arts 4.2): {@code round(stagger x keep^step)}, a shrug (0) below {@code chain_shrug_below}. A null profile (a
     * hit with no weapon moveset) is the tier path: {@code round(20 x regression^step)}. A body the chain does not apply to takes
     * the full {@link Poise#STAGGER_TICKS} every time.
     */
    public static int staggerTicks(LivingEntity target, int step, @javax.annotation.Nullable StunProfile profile, double rhythm) {
        if (!chains(target)) {
            return Poise.STAGGER_TICKS;
        }
        int length = chainLength(step, profile, rhythm);
        return length < PoiseData.chainRules().shrugBelow() ? 0 : length;
    }

    /** The chain length before the shrug floor, see {@link #staggerTicks(LivingEntity, int, StunProfile, double)}. */
    public static int chainLength(int step, @javax.annotation.Nullable StunProfile profile, double rhythm) {
        if (profile == null) {
            return chainLength(step, 0);
        }
        return profile.staggerLength(PoiseData.stunRules(), step, rhythm);
    }

    /** The ticks a shrug at {@code step} shows the {@code castlelib:braced} signal: the chain length, at least 1. */
    public static int braceTicks(int step, @javax.annotation.Nullable StunProfile profile, double rhythm) {
        return Math.max(1, chainLength(step, profile, rhythm));
    }

    /**
     * The chain's length before the shrug floor: {@code round(20 x regression^m')}, {@code m' = max(0, step - weight)}.
     * A shrug braces for this many ticks, at least 1 (PROVISIONAL(strike-restagger): the brace length is the stagger the
     * chain would have given, no number of its own; the strike batch's look work names the real one).
     */
    public static int chainLength(int step, int weight) {
        int m = Math.max(0, step - Math.max(0, weight));
        return (int) Math.round(Poise.STAGGER_TICKS * Math.pow(PoiseData.chainRules().regression(), m));
    }

    /** The ticks a shrug at {@code step} and {@code weight} shows the {@code castlelib:braced} signal: {@link #chainLength}, at least 1. */
    public static int braceTicks(int step, int weight) {
        return Math.max(1, chainLength(step, weight));
    }

    /**
     * True when the stagger chain applies to {@code target}: the chain is on and the body is a player, or a monster whose
     * {@code stagger_resist} says {@code "chain": true} (USER decisions.md:705).
     */
    public static boolean chains(LivingEntity target) {
        return PoiseData.chainRules().enabled() && (target instanceof Player || PoiseData.resistFor(target).chain());
    }

    /** The knockback of a stagger of {@code length} ticks: scaled by length / 20 when {@code chain_scales_knockback}. */
    public static double knockback(LivingEntity target, int length) {
        if (chains(target) && PoiseData.chainRules().scalesKnockback()) {
            return Poise.STAGGER_KNOCKBACK * length / Poise.STAGGER_TICKS;
        }
        return Poise.STAGGER_KNOCKBACK;
    }

    /**
     * The first tick hitstun may land again after a stagger that ends at {@code staggerEnd}: {@code stagger_immunity}
     * x the entity's {@code grace_mult}.
     */
    public static long immuneUntil(LivingEntity target, long staggerEnd) {
        int ticks = PoiseData.hitstunRules().staggerImmunity();
        if (ticks <= 0) {
            return staggerEnd;
        }
        double mult = PoiseData.resistFor(target).graceMult();
        return staggerEnd + Math.round(ticks * mult);
    }

    /**
     * Like {@link #immuneUntil(LivingEntity, long)} for a stagger of {@code length} ticks: with {@code chain_scales_immunity}
     * (USER decisions.md:706) the no-flinch time is {@code 2 x length x grace_mult} (40, 24, 14), else today's number.
     */
    public static long immuneUntil(LivingEntity target, long staggerEnd, int length) {
        if (chains(target) && PoiseData.chainRules().scalesImmunity()) {
            return staggerEnd + Math.round(IMMUNITY_PER_LENGTH * length * PoiseData.resistFor(target).graceMult());
        }
        return immuneUntil(target, staggerEnd);
    }
}
