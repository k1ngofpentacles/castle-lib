package dev.movingcastle.castlelib.spawn;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;

/**
 * The Sable half of {@link SpawnRing}'s blocker check. The only class in {@code spawn/} that names a Sable type; reached only
 * after {@code ModList.get().isLoaded("sable")}, so Castle Lib loads without Sable.
 */
final class SableSpawnBlocker {
    private SableSpawnBlocker() {
    }

    /** True when any Sable sub-level's world bounds meet {@code box}. */
    static boolean blocked(ServerLevel level, AABB box) {
        return Sable.HELPER.getAllIntersecting(level, new BoundingBox3d(box)).iterator().hasNext();
    }
}
