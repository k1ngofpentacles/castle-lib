package dev.movingcastle.castlelib.combat.dodge;

import javax.annotation.Nullable;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.Event;

/**
 * Posted on the game bus (server side) once per dodge, when a hit is negated in the first i-frame ticks (hitstun council,
 * {@code perfect_dodge_ticks} + {@code perfect_dodge_slack} in the poise data). The cooldown is already cut and the chain
 * cleared. For the later look and physiology hooks; Castle Lib draws and plays nothing.
 */
public class PerfectDodgeEvent extends Event {
    private final LivingEntity entity;
    @Nullable
    private final Entity attacker;
    private final int elapsed;

    public PerfectDodgeEvent(LivingEntity entity, @Nullable Entity attacker, int elapsed) {
        this.entity = entity;
        this.attacker = attacker;
        this.elapsed = elapsed;
    }

    /** The entity that dodged. */
    public LivingEntity getEntity() {
        return entity;
    }

    /** The source's causing entity (or direct entity), or null. */
    @Nullable
    public Entity getAttacker() {
        return attacker;
    }

    /** Ticks between the window opening and the negated hit (0 = the opening tick). */
    public int getElapsed() {
        return elapsed;
    }
}
