package dev.movingcastle.castlelib.spawn;

import dev.movingcastle.castlelib.CastleLib;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/**
 * Spawn-ring helper: finds a free spawn position for an entity type in a ring round a centre (by default 24 to 40 blocks out
 * horizontally, on the surface), never inside a Create contraption or a Sable sub-level.
 *
 * <p>Called on demand only: nothing ticks and nothing is cached across calls. Never loads a chunk: a candidate in an unloaded
 * chunk is rejected. Server thread only.
 *
 * <p>Each attempt picks a uniform angle and a radius uniform in area ({@code sqrt(lerp(u, min^2, max^2))}), so the ring is
 * not centre-heavy. A candidate is rejected when its chunk is not loaded, it is outside the world border or the build height,
 * the type's spawn placement refuses it (or, for a type with no registered placement, there is no solid floor below or there
 * is fluid at the feet), the type's spawn box collides, its block centre is outside {@code [minRadius, maxRadius]}
 * horizontally, or it is blocked: an entity of a type in {@link #BLOCKERS} or (with Sable loaded) a Sable sub-level meets the
 * spawn box grown by {@value #BLOCK_MARGIN} blocks.
 */
public final class SpawnRing {
    /**
     * Entity types a spawn must keep clear of: {@code castlelib:spawn_ring_blockers}. Holds Create's four contraption types
     * (all optional entries); other mods and datapacks may add to it.
     */
    public static final TagKey<EntityType<?>> BLOCKERS =
            TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "spawn_ring_blockers"));

    /** The spawn box is grown by this many blocks before it is tested against blockers. */
    public static final double BLOCK_MARGIN = 2.0;

    private static final double TWO_PI = Math.PI * 2.0;

    /** Resolved once: Sable present or not. Set on first use, never changes in a running game. */
    private static volatile Boolean sable;

    private SpawnRing() {
    }

    /** Where a candidate's y comes from. */
    public enum Placement {
        /** The top of the column ({@code Heightmap.Types.MOTION_BLOCKING_NO_LEAVES}): open ground. */
        SURFACE,
        /**
         * Scan outward from the centre's block y, nearest first ({@code dy = 0, -1, +1, -2, +2, ...} up to
         * {@code verticalRange}), for the first floor with room for the type: caves, the Otherside, under a roof. A floor
         * nearer the centre always wins over a roof top or the surface further away.
         */
        NEAR_CENTRE_Y
    }

    /**
     * Search options.
     *
     * @param minRadius     least horizontal distance from the centre, blocks (at least 0)
     * @param maxRadius     greatest horizontal distance from the centre, blocks (at least {@code minRadius})
     * @param attempts      candidates tried before giving up (at least 1)
     * @param placement     where a candidate's y comes from
     * @param verticalRange half-height of the {@link Placement#NEAR_CENTRE_Y} scan, blocks (at least 0; unused by SURFACE)
     */
    public record Options(double minRadius, double maxRadius, int attempts, Placement placement, int verticalRange) {
        /** 24 to 40 blocks, 16 attempts, surface, vertical range 8. */
        public static final Options DEFAULT = new Options(24, 40, 16, Placement.SURFACE, 8);

        /** Validates the ranges; throws {@link IllegalArgumentException} on a bad value. */
        public Options {
            Objects.requireNonNull(placement, "placement");
            if (!(minRadius >= 0) || !(maxRadius >= minRadius)) {
                throw new IllegalArgumentException("radius range [" + minRadius + ", " + maxRadius + "]");
            }
            if (attempts < 1) {
                throw new IllegalArgumentException("attempts " + attempts);
            }
            if (verticalRange < 0) {
                throw new IllegalArgumentException("verticalRange " + verticalRange);
            }
        }
    }

    /**
     * {@link #find(ServerLevel, Vec3, EntityType, RandomSource, Options)} with {@link Options#DEFAULT}.
     *
     * @return a free feet position, or empty when no attempt found one
     */
    public static Optional<BlockPos> find(ServerLevel level, Vec3 centre, EntityType<?> type, RandomSource random) {
        return find(level, centre, type, random, Options.DEFAULT);
    }

    /**
     * Tries up to {@code options.attempts()} candidates in the ring round {@code centre}; returns the first that passes every
     * check (see the class comment). No retries beyond the attempts. Never loads a chunk.
     *
     * @param level   the server level to spawn in
     * @param centre  the ring's centre; its y is used by {@link Placement#NEAR_CENTRE_Y}
     * @param type    the entity type to place (its spawn box and spawn placement decide what fits)
     * @param random  the random source for angle and radius
     * @param options ring size, attempts and placement
     * @return the feet position (block centre is {@code pos + 0.5} in x and z), or empty when no attempt succeeded
     */
    public static Optional<BlockPos> find(ServerLevel level, Vec3 centre, EntityType<?> type, RandomSource random, Options options) {
        double min2 = options.minRadius() * options.minRadius();
        double max2 = options.maxRadius() * options.maxRadius();
        boolean hasPlacement = SpawnPlacements.hasPlacement(type);
        for (int i = 0; i < options.attempts(); i++) {
            double angle = random.nextDouble() * TWO_PI;
            double r = Math.sqrt(Mth.lerp(random.nextDouble(), min2, max2));
            int x = Mth.floor(centre.x + Math.cos(angle) * r);
            int z = Mth.floor(centre.z + Math.sin(angle) * r);
            // the block centre must itself be in the ring (rounding to a block can move it up to 0.71 blocks)
            double dx = x + 0.5 - centre.x;
            double dz = z + 0.5 - centre.z;
            double d2 = dx * dx + dz * dz;
            if (d2 < min2 || d2 > max2) {
                continue;
            }
            // entities must be loaded too: otherwise the blocker check cannot see a contraption standing there
            if (!level.hasChunkAt(x, z)
                    || !level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(x >> 4, z >> 4))
                    || !level.getWorldBorder().isWithinBounds(x + 0.5, z + 0.5)) {
                continue;
            }
            BlockPos pos = options.placement() == Placement.SURFACE
                    ? surface(level, x, z)
                    : nearY(level, type, x, z, Mth.floor(centre.y), options.verticalRange());
            if (pos == null || !fits(level, type, pos, hasPlacement)) {
                continue;
            }
            AABB box = type.getSpawnAABB(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            if (!level.noCollision(box) || blocked(level, box.inflate(BLOCK_MARGIN))) {
                continue;
            }
            return Optional.of(pos);
        }
        return Optional.empty();
    }

    private static BlockPos surface(ServerLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        BlockPos pos = new BlockPos(x, y, z);
        return level.isOutsideBuildHeight(pos) ? null : pos;
    }

    private static BlockPos nearY(ServerLevel level, EntityType<?> type, int x, int z, int cy, int range) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int top = level.getMaxBuildHeight() - 1;
        int bottom = level.getMinBuildHeight() + 1;
        // nearest first: dy = 0, -1, +1, -2, +2, ... so a floor near the centre beats a roof top or the surface
        for (int k = 0; k <= 2 * range; k++) {
            int dy = (k & 1) == 0 ? -(k >> 1) : (k + 1) >> 1;
            int y = cy + dy;
            if (y > top || y < bottom) {
                continue;
            }
            m.set(x, y - 1, z);
            if (level.getBlockState(m).getCollisionShape(level, m).isEmpty()) {
                continue;
            }
            if (level.noCollision(type.getSpawnAABB(x + 0.5, y, z + 0.5))) {
                return new BlockPos(x, y, z);
            }
        }
        return null;
    }

    private static boolean fits(ServerLevel level, EntityType<?> type, BlockPos pos, boolean hasPlacement) {
        if (hasPlacement) {
            return SpawnPlacements.isSpawnPositionOk(type, level, pos);
        }
        BlockPos below = pos.below();
        BlockState floor = level.getBlockState(below);
        return floor.isFaceSturdy(level, below, Direction.UP) && level.getFluidState(pos).isEmpty();
    }

    private static boolean blocked(ServerLevel level, AABB box) {
        if (!level.getEntities((Entity) null, box, e -> e.getType().is(BLOCKERS)).isEmpty()) {
            return true;
        }
        return sablePresent() && SableSpawnBlocker.blocked(level, box);
    }

    private static boolean sablePresent() {
        Boolean s = sable;
        if (s == null) {
            s = ModList.get().isLoaded("sable");
            sable = s;
        }
        return s;
    }
}
