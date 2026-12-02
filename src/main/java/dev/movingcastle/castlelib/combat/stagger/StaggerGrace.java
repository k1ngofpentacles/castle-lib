package dev.movingcastle.castlelib.combat.stagger;

import dev.movingcastle.castlelib.combat.poise.Poise;
import dev.movingcastle.castlelib.combat.poise.PoiseData;
import net.minecraft.world.entity.LivingEntity;

/**
 * Whether an entity may be staggered now, and for how long; and how long the grace after a stagger lasts (card S-2,
 * first option: 40 ticks with no new stagger). This is the one place a later rule replaces: the hitstun council is
 * redesigning grace as regressive hitstun with hit tiers (PROVISIONAL(S-2)), and only these two methods change then.
 * {@code Poise} keeps one {@code long} (the grace end) per entry and asks here.
 */
public final class StaggerGrace {
    private StaggerGrace() {
    }

    /**
     * The stagger length for {@code target} at {@code now}, or 0 when it cannot be staggered (inside the grace that ends at
     * {@code graceUntil}).
     */
    public static int staggerTicks(LivingEntity target, long now, long graceUntil) {
        PoiseData.StaggerRules rules = PoiseData.staggerRules();
        if (rules.graceEnabled() && now < graceUntil) {
            return 0;
        }
        return Poise.STAGGER_TICKS;
    }

    /**
     * The first tick a new stagger may start after a stagger that ends at {@code staggerEnd}: {@code grace_ticks}
     * x the entity's {@code stagger_resist.grace_mult} (S-6), or {@code staggerEnd} itself with the grace switched off.
     */
    public static long graceUntil(LivingEntity target, long staggerEnd) {
        PoiseData.StaggerRules rules = PoiseData.staggerRules();
        if (!rules.graceEnabled() || rules.graceTicks() <= 0) {
            return staggerEnd;
        }
        double mult = PoiseData.resistFor(target).graceMult();
        return staggerEnd + Math.round(rules.graceTicks() * mult);
    }
}
