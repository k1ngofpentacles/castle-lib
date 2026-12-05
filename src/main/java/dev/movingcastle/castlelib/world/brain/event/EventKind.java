package dev.movingcastle.castlelib.world.brain.event;

import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * An event kind: code, registered by id in {@link EventKinds}; instances are data ({@link EventEntry}). Every event has a tell,
 * a window, the act, then it is done (RULING Q4). {@link #cast} must not change anything (the dry run calls it).
 */
public interface EventKind {
    ResourceLocation id();

    /** A cause for a dry run at this position, or null when nothing there could raise this event. Changes nothing. */
    @Nullable
    EventCause causeAt(ServerLevel level, EventEntry entry, Vec3 pos);

    /**
     * A cast in slices (part 1f): each {@link CastJob#step} is one small work item, so the runner can spread a cast over several
     * runs of the events allowance. Changes nothing.
     */
    CastJob beginCast(ServerLevel level, EventEntry entry, EventCause cause);

    /** Who would take part, all at once (the dry run is a command, not a tick). Changes nothing. */
    default EventCast cast(ServerLevel level, EventEntry entry, EventCause cause) {
        CastJob job = beginCast(level, entry, cause);
        while (!job.step()) {
            // each step is one slice; a command may run them back to back
        }
        return job.result();
    }

    /** A cast in progress. */
    interface CastJob {
        /** Runs one slice. Returns true when the cast is finished and {@link #result} may be read. */
        boolean step();

        EventCast result();
    }

    /**
     * Called once for an accepted cause (guards passed), before its pending cast is made: a kind may pick a better cause (lq-439: the
     * alarm's caller is the animal nearest the threat). The result is what the pending cast, {@link #onAccept} and the cast see.
     */
    default EventCause refine(ServerLevel level, EventEntry entry, EventCause cause) {
        return cause;
    }

    /**
     * World brain h1: a key that narrows the one-event-at-a-time guard and the region cooldown to one party (the herd flight keys by
     * herd, so a cow herd and a chicken flock may flee together). Null (the default, and for a cause with nobody behind it) keeps the
     * guard by kind alone. Must not change anything; it runs in the trigger path.
     */
    @Nullable
    default ResourceLocation guardKey(ServerLevel level, EventCause cause) {
        return null;
    }

    /**
     * Called when the runner accepts a cause (guards passed), before its cast is queued: the place for a tell that cannot wait for the
     * cast. The cast may still find nobody (refusal NOBODY), so a tell here must make sense alone (a lone animal startles and calls).
     */
    default void onAccept(ServerLevel level, EventEntry entry, EventCause cause) {
    }

    /** Called once when the event is accepted, before its first stage (set the kind's own cooldowns here). */
    void onStart(ServerLevel level, EventEntry entry, RunningEvent event);

    /** Called once when the event ends (done, or cancelled). */
    default void onEnd(ServerLevel level, EventEntry entry, RunningEvent event) {
    }

    /** The tell hook (a hook only in phase 1: {@link BrainTells}). */
    void tell(ServerLevel level, EventEntry entry, RunningEvent event);

    /** Ticks between the tell and the act. */
    int windowTicks(EventEntry entry);

    /** Runs one slice of the act. Returns true when the act is finished, false to be called again. */
    boolean act(ServerLevel level, EventEntry entry, RunningEvent event);
}
