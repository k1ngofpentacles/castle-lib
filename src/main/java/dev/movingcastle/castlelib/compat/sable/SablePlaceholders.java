package dev.movingcastle.castlelib.compat.sable;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * The placeholder chunk the Sable chunk guard ({@code mixin.sable.SableLevelAcceleratorMixin}) hands out for a chunk that is
 * not FULL (USER decisions.md:913). One per level, made on first use (an empty chunk is too dear to build per read), and
 * dropped when the server stops, so a closed world's level is not kept alive by its placeholder. Names no Sable type: it is
 * safe to load and register without Sable.
 */
public final class SablePlaceholders {
    private static final Map<Level, EmptyLevelChunk> BY_LEVEL = new HashMap<>();

    private SablePlaceholders() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, e -> clear());
    }

    public static synchronized EmptyLevelChunk get(Level level) {
        EmptyLevelChunk chunk = BY_LEVEL.get(level);
        if (chunk == null) {
            chunk = new EmptyLevelChunk(level, new ChunkPos(0, 0),
                    level.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS));
            BY_LEVEL.put(level, chunk);
        }
        return chunk;
    }

    public static synchronized void clear() {
        BY_LEVEL.clear();
    }
}
