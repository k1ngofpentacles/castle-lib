package dev.movingcastle.castlelib.combat.window;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.Event;

/**
 * A perfect block: a shield block inside the defender's open perfect-block window (user decision C-2, 2026-12-01).
 * Posted on the game bus ({@code NeoForge.EVENT_BUS}), server side, after the block's reward is set, so other mods can
 * react. Castle Lib itself does nothing more with it: no riposte state, no effect on the attacker (riposte is
 * Thaumic Concilium's spell).
 */
public class PerfectBlockEvent extends Event {
    private final LivingEntity defender;
    private final LivingEntity attacker;
    private final DamageSource source;

    public PerfectBlockEvent(LivingEntity defender, LivingEntity attacker, DamageSource source) {
        this.defender = defender;
        this.attacker = attacker;
        this.source = source;
    }

    public LivingEntity defender() {
        return defender;
    }

    /** The damage source's causing entity (a projectile's owner) when living, else null. */
    public LivingEntity attacker() {
        return attacker;
    }

    public DamageSource source() {
        return source;
    }
}
