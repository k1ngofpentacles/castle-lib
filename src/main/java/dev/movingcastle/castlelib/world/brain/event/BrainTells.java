package dev.movingcastle.castlelib.world.brain.event;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;

/**
 * The tell hooks of the events. They do nothing in phase 1: the sounds and sights are the chief's look work, see
 * {@code docs/consults/world-brain-tells.md}. No sound, no particle here.
 */
public final class BrainTells {
    private BrainTells() {
    }

    /** Before a herd's flight cascades: the alarmed animal's own flight is the first sight. */
    public static void alarm(ServerLevel level, BlockPos at, EntityType<?> type) {
    }

    /** Before a gathering event (a later part). */
    public static void gathering(ServerLevel level, BlockPos at) {
    }
}
