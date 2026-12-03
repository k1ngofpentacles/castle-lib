package dev.movingcastle.castlelib.portal.core;

import dev.movingcastle.castlelib.portal.PortalBootstrap;
import dev.movingcastle.castlelib.portal.PortalIds;
import dev.movingcastle.castlelib.portal.util.AabbUtil;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.HoldingSubLevel;
import dev.ryanhcode.sable.sublevel.storage.holding.SavedSubLevelPointer;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunk;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelData;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelStorage;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

public final class ShipDirectory {
    private static final String REGION_SUFFIX = ".slvlr";
    private static final int REGION_CHUNKS = 32;

    public enum State { LOADED, HELD, STORED }

    public record Entry(UUID uuid, State state, Vec3 position, String name, ChunkPos chunk) {}

    private ShipDirectory() {}

    public static List<Entry> list(ServerLevel level) {
        Map<UUID, Entry> entries = new LinkedHashMap<>();
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return List.of();

        for (ServerSubLevel sub : container.getAllSubLevels()) {
            if (sub.isRemoved()) continue;
            AABB box = AabbUtil.worldAabb(sub);
            Vec3 centre = box.getCenter();
            entries.put(sub.getUniqueId(), new Entry(sub.getUniqueId(), State.LOADED, centre,
                    sub.getName(), new ChunkPos((int) Math.floor(centre.x) >> 4, (int) Math.floor(centre.z) >> 4)));
        }

        SubLevelStorage storage = container.getHoldingChunkMap().getStorage();
        for (ChunkPos chunkPos : storedChunks(storage)) {
            SubLevelHoldingChunk chunk = storage.attemptLoadHoldingChunk(chunkPos);
            if (chunk == null) continue;
            for (SavedSubLevelPointer pointer : chunk.getSubLevelPointers()) {
                SubLevelData data = storage.attemptLoadSubLevel(chunkPos, pointer);
                if (data == null) continue;
                if (entries.containsKey(data.uuid())) continue;
                HoldingSubLevel held = container.getHoldingChunkMap().getHoldingSubLevel(data.uuid());
                BoundingBox3dc bounds = data.bounds();
                Vec3 centre = new Vec3(
                        (bounds.minX() + bounds.maxX()) / 2.0,
                        (bounds.minY() + bounds.maxY()) / 2.0,
                        (bounds.minZ() + bounds.maxZ()) / 2.0);
                entries.put(data.uuid(), new Entry(data.uuid(),
                        held != null ? State.HELD : State.STORED, centre, null, chunkPos));
            }
        }

        // castle-lib C1p3: a ship whose chunk unloaded since the last save is held in memory only; the region files
        // above do not have it yet, so the directory (and recovery) missed it until the next autosave.
        for (HoldingSubLevel held : heldInMemory(container)) {
            SubLevelData data = held.data();
            if (data == null || entries.containsKey(data.uuid())) continue;
            BoundingBox3dc bounds = data.bounds();
            Vec3 centre = new Vec3(
                    (bounds.minX() + bounds.maxX()) / 2.0,
                    (bounds.minY() + bounds.maxY()) / 2.0,
                    (bounds.minZ() + bounds.maxZ()) / 2.0);
            entries.put(data.uuid(), new Entry(data.uuid(), State.HELD, centre, null,
                    new ChunkPos((int) Math.floor(centre.x) >> 4, (int) Math.floor(centre.z) >> 4)));
        }

        return new ArrayList<>(entries.values());
    }

    private static volatile Field heldField;
    private static volatile boolean heldFieldFailed;

    /** Sable keeps unsaved held ships in a private map with no getter (SubLevelHoldingChunkMap.allHoldingSubLevels). */
    private static Collection<HoldingSubLevel> heldInMemory(ServerSubLevelContainer container) {
        if (heldFieldFailed) return List.of();
        try {
            Field f = heldField;
            if (f == null) {
                f = SubLevelHoldingChunkMap.class.getDeclaredField("allHoldingSubLevels");
                f.setAccessible(true);
                heldField = f;
            }
            Object map = f.get(container.getHoldingChunkMap());
            if (!(map instanceof Map<?, ?> m)) return List.of();
            List<HoldingSubLevel> out = new ArrayList<>(m.size());
            for (Object v : m.values()) {
                if (v instanceof HoldingSubLevel h) out.add(h);
            }
            return out;
        } catch (ReflectiveOperationException | RuntimeException e) {
            heldFieldFailed = true;
            PortalBootstrap.LOGGER.warn("[CastleLib/portals] cannot read Sable's unsaved held airships ({}); the ship list shows saved ones only until the next save",
                    e.toString());
            return List.of();
        }
    }

    public static Entry find(ServerLevel level, UUID uuid) {
        for (Entry entry : list(level)) {
            if (entry.uuid().equals(uuid)) return entry;
        }
        return null;
    }

    private static List<ChunkPos> storedChunks(SubLevelStorage storage) {
        Path folder = storage.getFolder();
        if (!Files.isDirectory(folder)) return List.of();
        List<ChunkPos> chunks = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            files.forEach(path -> {
                String name = path.getFileName().toString();
                if (!name.endsWith(REGION_SUFFIX)) return;
                String[] parts = name.substring(0, name.length() - REGION_SUFFIX.length()).split("\\.");
                if (parts.length != 3 || !parts[0].equals("r")) return;
                int regionX;
                int regionZ;
                try {
                    regionX = Integer.parseInt(parts[1]);
                    regionZ = Integer.parseInt(parts[2]);
                } catch (NumberFormatException e) {
                    return;
                }
                for (int x = 0; x < REGION_CHUNKS; x++) {
                    for (int z = 0; z < REGION_CHUNKS; z++) {
                        chunks.add(new ChunkPos((regionX << 5) + x, (regionZ << 5) + z));
                    }
                }
            });
        } catch (IOException e) {
            PortalBootstrap.LOGGER.warn("[CastleLib/portals] could not read stored airships in {}: {}", folder, e.getMessage());
        }
        return chunks;
    }
}
