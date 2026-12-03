package dev.movingcastle.castlelib.compat.stream;

import com.snissac.sabletrees.fell.TreeScanner;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The only class that names a Sable Trees type. Call it only when {@link StreamGate#sableTreesLoaded()}; this class loads
 * without Sable Trees as long as nothing touches it.
 */
public final class SableTreesLink {
    private SableTreesLink() {
    }

    /** Sable Trees' own rule for a natural tree (at least 2 logs, enough leaves, no player-placed logs) standing at {@code base}. */
    public static boolean isNatural(ServerLevel level, BlockPos base) {
        TreeScanner.Tree tree = TreeScanner.scanFromBase(level, base);
        return !tree.logs().isEmpty() && TreeScanner.isNatural(level, tree);
    }

    public static boolean isTreeLog(BlockState state) {
        return TreeScanner.isLog(state);
    }

    /**
     * Plans the unmaking of the standing non-DT tree {@code hit} belongs to (trunk base, whole scan, naturalness: Sable Trees'
     * own {@code findTrunkBase}, {@code scanFromBase}, {@code isNatural}); empty (stand aside) for a fallen trunk, a tree over
     * the caps or a tree that is not natural.
     */
    public static Optional<StreamPlan> plan(ServerLevel level, BlockPos hit, int maxLogs, int maxLeaves) {
        if (!TreeScanner.isLog(level.getBlockState(hit)) || !TreeScanner.isTrunkLog(level, hit)) {
            return Optional.empty();
        }
        long t0 = System.nanoTime();
        BlockPos base = TreeScanner.findTrunkBase(level, hit);
        TreeScanner.Tree tree = scanWholeTrunk(level, base);
        lastScanNanos = System.nanoTime() - t0;
        if (tree.logs().isEmpty() || !tree.logs().contains(hit) || tree.logs().size() > maxLogs || tree.leaves().size() > maxLeaves
                || !TreeScanner.isNatural(level, tree)) {
            return Optional.empty();
        }
        List<StreamPlan.Entry> entries = new ArrayList<>(tree.logs().size() + tree.leaves().size());
        for (BlockPos p : tree.logs()) {
            entries.add(new StreamPlan.Entry(p.immutable(), level.getBlockState(p).getBlock(), StreamPlan.Kind.LOG));
        }
        for (BlockPos p : tree.leaves()) {
            entries.add(new StreamPlan.Entry(p.immutable(), level.getBlockState(p).getBlock(), StreamPlan.Kind.LEAF));
        }
        ResourceLocation sapling = StreamTiers.saplingForLog(BuiltInRegistries.BLOCK.getKey(level.getBlockState(base).getBlock()))
                .orElseGet(() -> saplingFromLeaves(level, tree));
        return Optional.of(new StreamPlan(base.immutable(), null, sapling, null, entries, List.of(), ItemStack.EMPTY));
    }

    /** Tests: nanoseconds of the last plan's Sable Trees work (base, scans, merge, naturalness is not included). */
    public static volatile long lastScanNanos;

    /**
     * Sable Trees' scan from one base column treats the other base logs of a wide trunk as grounded roots of another tree and
     * leaves them (3 of a 2x2 trunk stay). A 2x2 square of same-kind logs at the base layer containing {@code base} is one trunk
     * (Sable Trees' own {@code wideTrunkGroup} test): scan from each of its four columns and merge the sets.
     */
    private static TreeScanner.Tree scanWholeTrunk(ServerLevel level, BlockPos base) {
        TreeScanner.Tree first = TreeScanner.scanFromBase(level, base);
        if (first.logs().isEmpty()) {
            return first;
        }
        net.minecraft.world.level.block.Block kind = level.getBlockState(base).getBlock();
        for (int dx = -1; dx <= 0; dx++) {
            for (int dz = -1; dz <= 0; dz++) {
                BlockPos[] square = {base.offset(dx, 0, dz), base.offset(dx + 1, 0, dz), base.offset(dx, 0, dz + 1), base.offset(dx + 1, 0, dz + 1)};
                boolean all = true;
                for (BlockPos p : square) {
                    all &= level.getBlockState(p).getBlock() == kind;
                }
                if (!all) {
                    continue;
                }
                java.util.Set<BlockPos> logs = new java.util.HashSet<>(first.logs());
                java.util.Set<BlockPos> leaves = new java.util.HashSet<>(first.leaves());
                for (BlockPos p : square) {
                    if (!p.equals(base)) {
                        TreeScanner.Tree t = TreeScanner.scanFromBase(level, p);
                        logs.addAll(t.logs());
                        leaves.addAll(t.leaves());
                    }
                }
                int lo = Integer.MAX_VALUE;
                int hi = Integer.MIN_VALUE;
                for (BlockPos p : logs) {
                    lo = Math.min(lo, p.getY());
                    hi = Math.max(hi, p.getY());
                }
                return new TreeScanner.Tree(logs, leaves, lo, hi);
            }
        }
        return first;
    }

    /** Fallback: the first {@code #minecraft:saplings} item among the felled leaves' normal (non-silk) loot rolls. */
    private static ResourceLocation saplingFromLeaves(ServerLevel level, TreeScanner.Tree tree) {
        for (BlockPos p : tree.leaves()) {
            BlockState state = level.getBlockState(p);
            for (ItemStack drop : Block.getDrops(state, level, p, null, null, ItemStack.EMPTY)) {
                if (drop.is(ItemTags.SAPLINGS)) {
                    return BuiltInRegistries.ITEM.getKey(drop.getItem());
                }
            }
        }
        return null;
    }
}
