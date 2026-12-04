package dev.movingcastle.castlelib.combat.poise;

import javax.annotation.Nullable;

import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.Event;

/**
 * Posted on the game bus (server side) when an entity's poise empties and the stagger chain has run out of length: the
 * stagger is shrugged off (design 15.8). The poise has refilled; there is no stagger, slow, knockback or charge reset, and
 * no {@link StaggerEvent}. Informational, not cancellable. PROVISIONAL(strike-restagger): the chain is a council draft.
 */
public class StaggerShrugEvent extends Event {
    private final LivingEntity target;
    @Nullable
    private final LivingEntity attacker;
    private final int step;

    /** A shrug at stagger chain step {@code step}. */
    public StaggerShrugEvent(LivingEntity target, @Nullable LivingEntity attacker, int step) {
        this.target = target;
        this.attacker = attacker;
        this.step = step;
    }

    /** The body that shrugged the stagger off. */
    public LivingEntity getTarget() {
        return target;
    }

    /** The entity whose hit emptied the poise, or null. */
    @Nullable
    public LivingEntity getAttacker() {
        return attacker;
    }

    /** The stagger chain step m of this shrug. */
    public int getStep() {
        return step;
    }
}
