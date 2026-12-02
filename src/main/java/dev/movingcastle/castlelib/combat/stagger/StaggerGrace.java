package dev.movingcastle.castlelib.combat.stagger;

import dev.movingcastle.castlelib.combat.poise.Poise;
import dev.movingcastle.castlelib.combat.poise.PoiseData;
import net.minecraft.world.entity.LivingEntity;

/**
 * The stagger length and what follows a stagger, in one place. Hitstun council answer H-4 ({@code USER} 2026-12-01)
 * replaced P5's provisional grace (no new stagger for 40 ticks): after a stagger the entity has 40 ticks of
 * <em>flinch-only immunity</em> (no hitstun; damage and poise still land, so a new stagger is possible once poise empties
 * again). One field, {@code stagger_immunity} in the {@code hitstun} block of the poise data, x the entry's
 * {@code stagger_resist.grace_mult}.
 */
public final class StaggerGrace {
    private StaggerGrace() {
    }

    /** The stagger length for {@code target}. */
    public static int staggerTicks(LivingEntity target) {
        return Poise.STAGGER_TICKS;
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
}
