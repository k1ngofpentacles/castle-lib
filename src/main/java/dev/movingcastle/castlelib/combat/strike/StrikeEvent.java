package dev.movingcastle.castlelib.combat.strike;

import javax.annotation.Nullable;

import dev.movingcastle.castlelib.combat.hitstun.HitTier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

/**
 * The strike wind-up's events, on the game bus, server side (design castle-lib-strike-windup section 8: the names other
 * mods see). {@link Start} when a click would queue a strike, {@link Land} when it is about to land, {@link Cancelled} when
 * a queued strike does not land.
 */
public abstract class StrikeEvent extends Event {
    /**
     * Why a strike did not land. S3a: OUT_OF_REACH, NOT_FACING, TARGET_GONE, ITEM_CHANGED, DIED_OR_LEFT at the landing. S3c: OUT_OF_TRACK
     * (the steer limit) at the landing; HIT, STAGGER, DODGE, FEINT, ITEM_CHANGED and DIED_OR_LEFT when it happens, during the wind-up.
     */
    public enum Reason {
        OUT_OF_REACH, NOT_FACING, TARGET_GONE, HIT, STAGGER, DODGE, FEINT, ITEM_CHANGED, DIED_OR_LEFT, OUT_OF_TRACK
    }

    private final LivingEntity attacker;
    private final LivingEntity target;

    protected StrikeEvent(LivingEntity attacker, LivingEntity target) {
        this.attacker = attacker;
        this.target = target;
    }

    /** The one striking: a player, or (lq-344 S4) a mob. */
    public LivingEntity getAttacker() {
        return attacker;
    }

    public LivingEntity getTarget() {
        return target;
    }

    /** A click is about to queue a strike. Cancel to refuse it (the attacker's client is told); set the length to 0 for an instant blow. */
    public static final class Start extends StrikeEvent implements ICancellableEvent {
        private final ItemStack stack;
        private int windup;

        public Start(LivingEntity attacker, LivingEntity target, ItemStack stack, int windup) {
            super(attacker, target);
            this.stack = stack;
            this.windup = windup;
        }

        public ItemStack getStack() {
            return stack;
        }

        /** The wind-up in ticks (the moveset's, scaled by the attacker's body). */
        public int getWindup() {
            return windup;
        }

        /** Sets the wind-up; 0 or less makes the blow instant, more than 31 is cut to 31. */
        public void setWindup(int ticks) {
            this.windup = ticks;
        }
    }

    /** A queued strike passed every landing check and is about to call {@code Player.attack}. Cancel to make it a miss. */
    public static final class Land extends StrikeEvent implements ICancellableEvent {
        public Land(LivingEntity attacker, LivingEntity target) {
            super(attacker, target);
        }
    }

    /**
     * A hit on a body with a strike loading was poised through (lq-344 S3c, design 15.4): its damage and poise damage landed in
     * full, no stun was set and no hitstun event posted, and the strike goes on. Same shape as {@code HitstunEvent}: the
     * {@code target} is the body hit (the one striking), the {@code attacker} who hit it (may be null), {@code ticks} the stun it
     * would have taken (below the hold), {@code chain} its place in the chain. Not a {@code StrikeEvent}: here the target is the
     * striker, not the strike's victim. Informational.
     */
    public static final class PoisedThrough extends Event {
        private final LivingEntity target;
        private final LivingEntity attacker;
        private final HitTier tier;
        private final int ticks;
        private final int chain;

        public PoisedThrough(LivingEntity target, @Nullable LivingEntity attacker, HitTier tier, int ticks, int chain) {
            this.target = target;
            this.attacker = attacker;
            this.tier = tier;
            this.ticks = ticks;
            this.chain = chain;
        }

        /** The body hit (the one with a strike loading). */
        public LivingEntity getTarget() {
            return target;
        }

        /** Who hit it; null when unknown. */
        @Nullable
        public LivingEntity getAttacker() {
            return attacker;
        }

        public HitTier getTier() {
            return tier;
        }

        /** The stun the hit would have set, after the victim's resistance and the chain: below the hold. */
        public int getTicks() {
            return ticks;
        }

        /** The hit's place n in the victim's chain. */
        public int getChain() {
            return chain;
        }
    }

    /** A queued strike did not land. Informational. */
    public static final class Cancelled extends StrikeEvent {
        private final Reason reason;

        public Cancelled(LivingEntity attacker, LivingEntity target, Reason reason) {
            super(attacker, target);
            this.reason = reason;
        }

        public Reason getReason() {
            return reason;
        }
    }
}
