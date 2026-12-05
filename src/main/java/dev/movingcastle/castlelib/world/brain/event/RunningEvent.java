package dev.movingcastle.castlelib.world.brain.event;

import net.minecraft.server.level.ServerLevel;

/**
 * An event in progress: tell, window, act, done. Held only while it runs (the group record in its cast goes with it). The
 * kind may use {@code cursor}, {@code baseSet} and {@code baseAngle} as its own slice state.
 */
public final class RunningEvent {
    public enum Stage {
        TELL, WINDOW, ACT, DONE
    }

    public final EventKind kind;
    public final EventTables.Named named;
    public final ServerLevel level;
    public final EventCause cause;
    public final EventCast cast;
    public final long startTick;
    /** World brain h1: the guard key of the cause (see {@link EventKind#guardKey}); null keys by kind alone. Set by the runner when the event starts. */
    @javax.annotation.Nullable
    public net.minecraft.resources.ResourceLocation guardKey;
    public Stage stage = Stage.TELL;
    public int cursor;
    public boolean baseSet;
    public double baseAngle;
    /** The group record with its issued id and its flight state; starts as the cast's (id 0), the runner issues the id. */
    @javax.annotation.Nullable
    public dev.movingcastle.castlelib.world.brain.GroupRecord group;

    /** The game tick the cause was accepted (its cast queued): start delays of orders count from it (lq-333 p2a7, PROVISIONAL(wb-5)). */
    public final long causeTick;
    /** A kind's own act state: member ids in the order they are given orders, and each one's designed delay (null until prepared). */
    public int[] actIds;
    public int[] actDelays;

    /** The delay still to wait for an order whose designed delay is {@code designed}: counted from the cause, never negative. */
    public int delayFromCause(int designed, long now) {
        long left = designed - (now - causeTick);
        return left <= 0L ? 0 : (int) left;
    }

    RunningEvent(EventKind kind, EventTables.Named named, ServerLevel level, EventCause cause, EventCast cast, long causeTick) {
        this.causeTick = causeTick;
        this.kind = kind;
        this.named = named;
        this.level = level;
        this.cause = cause;
        this.cast = cast;
        this.group = cast.group();
        this.startTick = level.getGameTime();
    }

    public EventEntry entry() {
        return named.entry();
    }
}
