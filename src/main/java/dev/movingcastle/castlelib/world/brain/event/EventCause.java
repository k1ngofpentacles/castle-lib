package dev.movingcastle.castlelib.world.brain.event;

import net.minecraft.world.phys.Vec3;

/**
 * Why an event may start: where the cause is, which entity raised the alarm (an entity id, or -1), a short reason for the
 * trace and the dry run, and what kind of cause it was (the tell hooks read it). An event needs a real cause (W4: the world
 * proposes, a budget decides).
 */
public record EventCause(Vec3 pos, int alarmedId, String why, Kind kind) {
    /** What raised the event. */
    public enum Kind {
        HURT, SIGHT, CARCASS, DRY_RUN
    }
}
