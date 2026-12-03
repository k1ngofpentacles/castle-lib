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
    public Stage stage = Stage.TELL;
    public int cursor;
    public boolean baseSet;
    public double baseAngle;
    /** The group record with its issued id and its flight state; starts as the cast's (id 0), the runner issues the id. */
    @javax.annotation.Nullable
    public dev.movingcastle.castlelib.world.brain.GroupRecord group;

    RunningEvent(EventKind kind, EventTables.Named named, ServerLevel level, EventCause cause, EventCast cast) {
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
