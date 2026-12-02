package dev.movingcastle.castlelib.combat.poise;

import javax.annotation.Nullable;

import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.Event;

/**
 * Posted on the game bus (server side) when an entity's poise reaches 0 and it is staggered
 * (docs/design/castle-lib-combat.md section 3). Informational: the stagger has already been applied.
 */
public class StaggerEvent extends Event {
    private final LivingEntity target;
    @Nullable
    private final LivingEntity attacker;
    private final int ticks;

    public StaggerEvent(LivingEntity target, @Nullable LivingEntity attacker, int ticks) {
        this.target = target;
        this.attacker = attacker;
        this.ticks = ticks;
    }

    /** The staggered entity. */
    public LivingEntity getTarget() {
        return target;
    }

    /** The entity whose hit broke the poise, or null (a hit with no attacker). */
    @Nullable
    public LivingEntity getAttacker() {
        return attacker;
    }

    /** Stagger length in ticks. */
    public int getTicks() {
        return ticks;
    }
}
