package dev.movingcastle.castlelib.world.brain;

import net.minecraft.world.phys.Vec3;

/**
 * One order the brain gives a directed mob. {@code startDelay} and {@code expiry} are in ticks from the moment it is given
 * (the expiry counts from the give, so a long delay shortens the active time). {@code heading} is optional (FLEE_FROM only):
 * the direction from {@code pos} to flee along, so an event can SCATTER or RUN; null means straight away from {@code pos}.
 * {@code amount} is the flee distance, or the stay-near radius, in blocks. {@code next} is optional (GO_TO only): the order the
 * goal takes over the moment the mob arrives (its start delay is ignored and its expiry counts from the original give), so a
 * "go there, then stay near" is one order and needs no watcher.
 */
public record Order(Kind kind, Vec3 pos, double amount, Vec3 heading, double speed, int startDelay, int expiry, Order next) {
    public enum Kind {
        FLEE_FROM, GO_TO, STAY_NEAR
    }

    public Order(Kind kind, Vec3 pos, double amount, Vec3 heading, double speed, int startDelay, int expiry) {
        this(kind, pos, amount, heading, speed, startDelay, expiry, null);
    }

    public static Order fleeFrom(Vec3 pos, double distance, Vec3 heading, double speed, int startDelay, int expiry) {
        return new Order(Kind.FLEE_FROM, pos, distance, heading, speed, startDelay, expiry);
    }

    public static Order goTo(Vec3 pos, double speed, int startDelay, int expiry) {
        return new Order(Kind.GO_TO, pos, 0.0, null, speed, startDelay, expiry);
    }

    public static Order stayNear(Vec3 pos, double radius, double speed, int startDelay, int expiry) {
        return new Order(Kind.STAY_NEAR, pos, radius, null, speed, startDelay, expiry);
    }

    /** A GO_TO that becomes {@code then} on arrival. */
    public Order andThen(Order then) {
        return new Order(kind, pos, amount, heading, speed, startDelay, expiry, then);
    }
}
