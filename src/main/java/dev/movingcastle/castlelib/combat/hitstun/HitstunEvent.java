package dev.movingcastle.castlelib.combat.hitstun;

import javax.annotation.Nullable;

import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.Event;

/**
 * Posted on the game bus (server side) when a hit stuns its target (a braced hit, a tick-tier hit, or a hit inside the
 * post-stagger immunity posts nothing). Informational, not cancelable: the stun is already set. The flinch look listens
 * later (no look now).
 */
public class HitstunEvent extends Event {
    private final LivingEntity target;
    @Nullable
    private final LivingEntity attacker;
    private final HitTier tier;
    private final int ticks;
    private final int chain;

    public HitstunEvent(LivingEntity target, @Nullable LivingEntity attacker, HitTier tier, int ticks, int chain) {
        this.target = target;
        this.attacker = attacker;
        this.tier = tier;
        this.ticks = ticks;
        this.chain = chain;
    }

    public LivingEntity getTarget() {
        return target;
    }

    /** The attacker, or null. */
    @Nullable
    public LivingEntity getAttacker() {
        return attacker;
    }

    public HitTier getTier() {
        return tier;
    }

    /** The stun length in ticks. */
    public int getTicks() {
        return ticks;
    }

    /** The chain step n this hit's stun used (0 for the first hit of a chain). */
    public int getChain() {
        return chain;
    }
}
