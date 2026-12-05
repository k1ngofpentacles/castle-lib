package dev.movingcastle.castlelib.world.brain.event;

import net.minecraft.world.phys.Vec3;

/**
 * Why an event may start: where the cause is, which entity raised the alarm (an entity id, or -1), a short reason for the
 * trace and the dry run, and what kind of cause it was (the tell hooks read it). An event needs a real cause (W4: the world
 * proposes, a budget decides).
 */
public record EventCause(Vec3 pos, int alarmedId, String why, Kind kind, double reach) {
    /** What raised the event. */
    public enum Kind {
        HURT, SIGHT, CARCASS, DRY_RUN,
        /** PROVISIONAL(ga): an explosion (group awareness); {@code reach} is its hearing reach in blocks. */
        BLAST
    }

    /** A cause with no reach (every cause but a blast). */
    public EventCause(Vec3 pos, int alarmedId, String why, Kind kind) {
        this(pos, alarmedId, why, kind, 0.0);
    }
}
