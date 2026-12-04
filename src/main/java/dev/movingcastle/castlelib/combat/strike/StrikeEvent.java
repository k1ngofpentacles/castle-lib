package dev.movingcastle.castlelib.combat.strike;

import net.minecraft.server.level.ServerPlayer;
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
    /** Why a strike did not land. S3a posts OUT_OF_REACH, NOT_FACING, TARGET_GONE, ITEM_CHANGED and DIED_OR_LEFT; the rest are later parts'. */
    public enum Reason {
        OUT_OF_REACH, NOT_FACING, TARGET_GONE, HIT, STAGGER, DODGE, FEINT, ITEM_CHANGED, DIED_OR_LEFT
    }

    private final ServerPlayer attacker;
    private final LivingEntity target;

    protected StrikeEvent(ServerPlayer attacker, LivingEntity target) {
        this.attacker = attacker;
        this.target = target;
    }

    public ServerPlayer getAttacker() {
        return attacker;
    }

    public LivingEntity getTarget() {
        return target;
    }

    /** A click is about to queue a strike. Cancel to refuse it (the attacker's client is told); set the length to 0 for an instant blow. */
    public static final class Start extends StrikeEvent implements ICancellableEvent {
        private final ItemStack stack;
        private int windup;

        public Start(ServerPlayer attacker, LivingEntity target, ItemStack stack, int windup) {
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
        public Land(ServerPlayer attacker, LivingEntity target) {
            super(attacker, target);
        }
    }

    /** A queued strike did not land. Informational. */
    public static final class Cancelled extends StrikeEvent {
        private final Reason reason;

        public Cancelled(ServerPlayer attacker, LivingEntity target, Reason reason) {
            super(attacker, target);
            this.reason = reason;
        }

        public Reason getReason() {
            return reason;
        }
    }
}
