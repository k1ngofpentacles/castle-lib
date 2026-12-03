package dev.movingcastle.castlelib.portal.core;

import dev.movingcastle.castlelib.portal.PortalBootstrap;
import dev.movingcastle.castlelib.portal.api.AeroPortalType;
import dev.movingcastle.castlelib.portal.api.PortalScanPlan;
import dev.movingcastle.castlelib.portal.util.PortalBlockSearch;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Cached portal index (card P-1): per level and chunk, the packed positions of blocks the current scan plan's palette filter
 * accepts, so the per-ship scan looks only at those instead of walking every block under a ship's box. Names no Sable type:
 * the block-change mixin calls {@link #onBlockChanged} on every server chunk write and it returns at once unless the index
 * is active. A chunk is filled on first use by a scan (never on load); a
 * chunk absent from the map is simply not indexed yet, and a change to it is ignored because the later fill reads the live
 * blocks. A new scan plan object empties every level (rebuilt lazily by the next scan).
 */
public final class PortalIndex {
    /** System property the mixin plugin sets after the {@code LevelChunk.setBlockState} hook applied. */
    public static final String HOOK_PROPERTY = "castlelib.portalIndexHookApplied";

    private static volatile boolean active = false;
    private static volatile PortalScanPlan builtPlan;
    private static final Map<ServerLevel, LevelIndex> LEVELS = new ConcurrentHashMap<>();

    private PortalIndex() {}

    /** What a scan remembers about one ship. */
    public static final class ShipRecord {
        double minX, minY, minZ, maxX, maxY, maxZ;
        long generation;
        boolean hit;
        int stamp;
    }

    /** One level's index. Main-thread state, except {@code chunks} which an off-thread write may only remove from. */
    public static final class LevelIndex {
        final ConcurrentHashMap<Long, LongOpenHashSet> chunks = new ConcurrentHashMap<>();
        final Map<UUID, ShipRecord> ships = new HashMap<>();
        volatile long generation = 0L;
        int scanStamp = 0;

        public long generation() { return generation; }
        public int chunkCount() { return chunks.size(); }

        /** The indexed positions of one chunk, or null when the chunk is not indexed (test hook). */
        public LongOpenHashSet positions(int chunkX, int chunkZ) { return chunks.get(ChunkPos.asLong(chunkX, chunkZ)); }
    }

    /** Called at common setup: reads the mixin plugin's result and decides the path. Returns true when the index is in use. */
    public static boolean setup() {
        active = Boolean.getBoolean(HOOK_PROPERTY);
        if (active) {
            PortalBootstrap.LOGGER.info("[CastleLib/portals] portal scan path: cached portal index (block-change hook applied)");
        } else {
            PortalBootstrap.LOGGER.warn("[CastleLib/portals] portal scan path: upstream block search (the LevelChunk.setBlockState hook did not apply)");
        }
        return active;
    }

    public static boolean isActive() {
        return active;
    }

    /** The level's index, created on first use; first rebuilds every level when the plan object changed. */
    public static LevelIndex forLevel(ServerLevel level, PortalScanPlan plan) {
        if (plan != builtPlan) {
            builtPlan = plan;
            for (LevelIndex li : LEVELS.values()) {
                li.chunks.clear();
                li.generation++;
            }
        }
        return LEVELS.computeIfAbsent(level, l -> new LevelIndex());
    }

    /** The level's index if one exists (tests, events). */
    public static LevelIndex peek(ServerLevel level) {
        return LEVELS.get(level);
    }

    static ShipRecord record(LevelIndex li, UUID id) {
        return li.ships.computeIfAbsent(id, k -> new ShipRecord());
    }

    // ---- block changes (called from the mixin; keep the early returns first) ----

    public static void onBlockChanged(ServerLevel level, BlockPos pos, BlockState oldState, BlockState newState) {
        if (!active) return;
        LevelIndex li = LEVELS.get(level);
        if (li == null) return;
        long key = ChunkPos.asLong(pos);
        LongOpenHashSet set = li.chunks.get(key);
        if (set == null) return;
        PortalScanPlan plan = builtPlan;
        if (plan == null) return;
        if (!level.getServer().isSameThread()) {
            // castle-lib C1p4 triage #4: drop the chunk (the next search re-reads it) and wake still ships
            li.chunks.remove(key);
            li.generation++;
            return;
        }
        Predicate<BlockState> filter = plan.paletteFilter();
        boolean was = filter.test(oldState);
        boolean now = filter.test(newState);
        if (!was && !now) return;
        long packed = pos.asLong();
        if (now) set.add(packed);
        else set.remove(packed);
        li.generation++;
    }

    // ---- chunk lifecycle ----

    /**
     * castle-lib C1p4 triage #5/#6: chunks are filled only on first use by a scan, never on load. Sable posts
     * {@code ChunkEvent.Load} for its plot chunks and no unload for them, and the load event's thread is not known here;
     * a lazy fill on the server thread avoids both.
     */
    public static void onChunkUnload(ServerLevel level, ChunkPos pos) {
        LevelIndex li = LEVELS.get(level);
        if (li != null) li.chunks.remove(pos.toLong());
    }

    /** A level with no ships keeps no ship records (triage #10). */
    static void forgetShips(ServerLevel level) {
        LevelIndex li = LEVELS.get(level);
        if (li != null && !li.ships.isEmpty()) li.ships.clear();
    }

    public static void onLevelUnload(ServerLevel level) {
        LEVELS.remove(level);
    }

    public static void clearAll() {
        LEVELS.clear();
        builtPlan = null;
    }

    private static LongOpenHashSet fill(LevelIndex li, long key, LevelChunk chunk, PortalScanPlan plan) {
        LongOpenHashSet set = new LongOpenHashSet();
        Predicate<BlockState> filter = plan.paletteFilter();
        LevelChunkSection[] sections = chunk.getSections();
        int baseX = chunk.getPos().getMinBlockX();
        int baseZ = chunk.getPos().getMinBlockZ();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            if (section == null || section.hasOnlyAir()) continue;
            if (!section.maybeHas(filter)) continue;
            int baseY = chunk.getSectionYFromSectionIndex(i) << 4;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (filter.test(section.getBlockState(x, y, z))) {
                            set.add(BlockPos.asLong(baseX + x, baseY + y, baseZ + z));
                        }
                    }
                }
            }
        }
        li.chunks.put(key, set);
        if (!set.isEmpty()) li.generation++;
        return set;
    }

    // ---- the indexed search ----

    /**
     * The same answer as {@link PortalBlockSearch#find} (first match in chunk, then y, x, z order) but reading only the
     * indexed positions. Null when no indexed position under the box matches.
     */
    static PortalBlockSearch.Hit find(ServerLevel level, LevelIndex li, AABB aabb, PortalScanPlan plan) {
        int x0 = Mth.floor(aabb.minX);
        int x1 = Mth.floor(aabb.maxX);
        int z0 = Mth.floor(aabb.minZ);
        int z1 = Mth.floor(aabb.maxZ);
        int y0 = Math.max(Mth.floor(aabb.minY), level.getMinBuildHeight());
        int y1 = Math.min(Mth.floor(aabb.maxY), level.getMaxBuildHeight() - 1);
        if (y1 < y0) return null;

        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
            for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
                long key = ChunkPos.asLong(cx, cz);
                LongOpenHashSet set = li.chunks.get(key);
                if (set == null) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) continue;
                    set = fill(li, key, chunk, plan);
                }
                if (set.isEmpty()) continue;

                int bx = Integer.MIN_VALUE, by = 0, bz = 0;
                AeroPortalType bestType = null;
                for (LongIterator it = set.iterator(); it.hasNext(); ) {
                    long packed = it.nextLong();
                    int x = BlockPos.getX(packed);
                    int y = BlockPos.getY(packed);
                    int z = BlockPos.getZ(packed);
                    if (x < x0 || x > x1 || y < y0 || y > y1 || z < z0 || z > z1) continue;
                    if (bestType != null && !before(x, y, z, bx, by, bz)) continue;
                    AeroPortalType type = plan.match(level.getBlockState(new BlockPos(x, y, z)));
                    if (type == null) continue;
                    bx = x;
                    by = y;
                    bz = z;
                    bestType = type;
                }
                if (bestType != null) return new PortalBlockSearch.Hit(new BlockPos(bx, by, bz), bestType);
            }
        }
        return null;
    }

    /** Upstream walks y, then x, then z inside a chunk. */
    private static boolean before(int x, int y, int z, int bx, int by, int bz) {
        if (y != by) return y < by;
        if (x != bx) return x < bx;
        return z < bz;
    }

    // ---- ship records ----

    /** True when the ship may be skipped: it did not move, nothing in the level changed, and last time it found no portal. */
    static boolean canSkip(LevelIndex li, UUID id, AABB aabb) {
        ShipRecord r = li.ships.get(id);
        if (r == null || r.hit || r.generation != li.generation) return false;
        final double eps = 1.0 / 64.0;
        return Math.abs(aabb.minX - r.minX) < eps && Math.abs(aabb.minY - r.minY) < eps && Math.abs(aabb.minZ - r.minZ) < eps
                && Math.abs(aabb.maxX - r.maxX) < eps && Math.abs(aabb.maxY - r.maxY) < eps && Math.abs(aabb.maxZ - r.maxZ) < eps;
    }

    static void remember(LevelIndex li, UUID id, AABB aabb, boolean hit) {
        ShipRecord r = record(li, id);
        r.minX = aabb.minX;
        r.minY = aabb.minY;
        r.minZ = aabb.minZ;
        r.maxX = aabb.maxX;
        r.maxY = aabb.maxY;
        r.maxZ = aabb.maxZ;
        r.generation = li.generation;
        r.hit = hit;
        r.stamp = li.scanStamp;
    }

    static void touch(LevelIndex li, UUID id) {
        ShipRecord r = li.ships.get(id);
        if (r != null) r.stamp = li.scanStamp;
    }

    static void beginScan(LevelIndex li) {
        li.scanStamp++;
    }

    static void endScan(LevelIndex li) {
        int stamp = li.scanStamp;
        li.ships.values().removeIf(r -> r.stamp != stamp);
    }
}
