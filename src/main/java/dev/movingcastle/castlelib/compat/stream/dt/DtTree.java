package dev.movingcastle.castlelib.compat.stream.dt;

import com.dtteam.dynamictrees.api.network.MapSignal;
import com.dtteam.dynamictrees.api.network.NodeInspector;
import com.dtteam.dynamictrees.api.voxmap.BlockPosBounds;
import com.dtteam.dynamictrees.api.voxmap.SimpleVoxmap;
import com.dtteam.dynamictrees.block.branch.BranchBlock;
import com.dtteam.dynamictrees.block.branch.TrunkShellBlock;
import com.dtteam.dynamictrees.block.soil.SoilBlock;
import com.dtteam.dynamictrees.systems.nodemapper.FindEndsNode;
import com.dtteam.dynamictrees.systems.nodemapper.NetVolumeNode;
import com.dtteam.dynamictrees.tree.TreeHelper;
import com.dtteam.dynamictrees.tree.family.Family;
import com.dtteam.dynamictrees.tree.species.Species;
import dev.movingcastle.castlelib.compat.stream.StreamPlan;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Every Dynamic Trees call of the unmaking chop: the read-only whole-tree analysis (as {@code BranchBlock.destroyBranchFromNode}
 * with {@code wholeTree = true}, BranchBlock.java:337-383, but nothing is destroyed), and the silent removal of branches,
 * trunk shells and rooty soil. Load only when Dynamic Trees is present.
 */
public final class DtTree {
    private DtTree() {
    }

    /** A branch or a trunk shell: the blocks that start a Dynamic Trees chop. */
    public static boolean isDtPart(BlockState state) {
        return state.getBlock() instanceof BranchBlock || state.getBlock() instanceof TrunkShellBlock;
    }

    private static final class Collector implements NodeInspector {
        final Map<BlockPos, BlockState> branches = new LinkedHashMap<>();

        @Override
        public boolean run(BlockState state, LevelAccessor level, BlockPos pos, Direction fromDir) {
            if (TreeHelper.isBranch(state)) {
                branches.putIfAbsent(pos.immutable(), state);
            }
            return true;
        }

        @Override
        public boolean returnRun(BlockState state, LevelAccessor level, BlockPos pos, Direction fromDir) {
            return false;
        }
    }

    /**
     * Plans the unmaking of the standing DT tree {@code hit} belongs to; empty (stand aside) when it has no rooty soil,
     * its analysis overflows, or it is over the caps. A DT tree counts as natural: DT branches come only from growth.
     */
    public static Optional<StreamPlan> plan(ServerLevel level, BlockPos hit, ItemStack silkTool, int maxLogs, int maxLeaves) {
        BlockPos core = TreeHelper.dereferenceTrunkShell(level, hit);
        BlockState coreState = level.getBlockState(core);
        BranchBlock branch = TreeHelper.getBranch(coreState);
        if (branch == null) {
            return Optional.empty();
        }
        BlockPos root = TreeHelper.findRootNode(level, core);
        if (root == BlockPos.ZERO) {
            return Optional.empty();
        }
        Species species = DtPlanting.speciesAt(level, root).orElse(null);
        if (species == null) {
            return Optional.empty();
        }
        Collector collector = new Collector();
        NetVolumeNode volume = new NetVolumeNode();
        FindEndsNode ends = new FindEndsNode();
        MapSignal signal = new MapSignal(collector, volume, ends);
        signal.destroyLoopedNodes = false;
        branch.analyse(coreState, level, core, null, signal);
        if (signal.overflow || collector.branches.isEmpty() || collector.branches.size() > maxLogs) {
            return Optional.empty();
        }
        List<BlockPos> leafPositions = findLeaves(level, branch, species, ends.getEnds(), collector.branches.keySet());
        if (leafPositions.size() > maxLeaves) {
            return Optional.empty();
        }
        List<StreamPlan.Entry> entries = new ArrayList<>(collector.branches.size() + leafPositions.size());
        for (Map.Entry<BlockPos, BlockState> e : collector.branches.entrySet()) {
            entries.add(new StreamPlan.Entry(e.getKey(), e.getValue().getBlock(), StreamPlan.Kind.DT_BRANCH));
        }
        for (BlockPos p : leafPositions) {
            entries.add(new StreamPlan.Entry(p, level.getBlockState(p).getBlock(), StreamPlan.Kind.LEAF));
        }
        List<ItemStack> wood = species.getBranchesDrops(level, volume.getVolume(), silkTool);
        ItemStack seed = species.hasSeed() ? species.getSeedStack(1) : ItemStack.EMPTY;
        return Optional.of(new StreamPlan(root.above(), species.getRegistryName(), null, root, entries, wood, seed));
    }

    /** The leaves DT's own whole-tree destruction would take (BranchBlock.destroyLeaves, :402-455), found without removing them. */
    private static List<BlockPos> findLeaves(ServerLevel level, BranchBlock branch, Species species, List<BlockPos> endPoints,
                                             java.util.Set<BlockPos> own) {
        List<BlockPos> found = new ArrayList<>();
        if (endPoints.isEmpty()) {
            return found;
        }
        Family branchFamily = branch.getFamily();
        BlockPosBounds bounds = branchFamily.expandLeavesBlockBounds(new BlockPosBounds(endPoints));
        SimpleVoxmap leafMap = new SimpleVoxmap(bounds);
        for (BlockPos endPos : endPoints) {
            for (BlockPos leafPos : branchFamily.expandLeavesBlockBounds(new BlockPosBounds(endPos))) {
                leafMap.setVoxel(leafPos, (byte) 1);
            }
            leafMap.setVoxel(endPos, (byte) 0);
        }
        Family family = species.getFamily();
        BranchBlock familyBranch = family.getBranch().orElse(null);
        if (familyBranch == null) {
            return found;
        }
        int primaryThickness = family.getPrimaryThickness();
        for (BlockPos findPos : branchFamily.expandLeavesBlockBounds(bounds)) {
            BlockState findState = level.getBlockState(findPos);
            // DT's own pass runs after this tree's branches are gone, so only twigs of a neighbouring tree protect leaves; ours still stand here
            if (!own.contains(findPos) && familyBranch.getRadius(findState) == primaryThickness) {
                for (BlockPos.MutableBlockPos leafPos : species.getLeavesProperties().getCellKit().getLeafCluster().getAllNonZero()) {
                    leafMap.setVoxel(findPos.getX() + leafPos.getX(), findPos.getY() + leafPos.getY(), findPos.getZ() + leafPos.getZ(), (byte) 0);
                }
            }
        }
        for (SimpleVoxmap.VoxmapCell cell : leafMap.getAllNonZeroCells()) {
            BlockPos.MutableBlockPos pos = cell.getPos();
            BlockState state = level.getBlockState(pos);
            if (family.isCompatibleGenericLeaves(species, state, level, pos)) {
                found.add(pos.immutable());
            }
        }
        return found;
    }

    private static BlockState replacement(BlockState old) {
        var fluid = old.getFluidState();
        return fluid.isEmpty() ? Blocks.AIR.defaultBlockState() : fluid.createLegacyBlock();
    }

    /** Removes one branch with flag 2 only, through DT's own ignore mode (BranchBlock.java:578-582), and the trunk shells around a thick core. */
    public static void removeBranch(ServerLevel level, BlockPos pos) {
        BlockState now = level.getBlockState(pos);
        if (!(now.getBlock() instanceof BranchBlock branch)) {
            return;
        }
        boolean thick = branch.getRadius(now) > 8;
        branch.setBlockStateIgnored(level, pos, replacement(now), 2);
        if (thick) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    BlockPos p = pos.offset(dx, 0, dz);
                    BlockState s = level.getBlockState(p);
                    if (s.getBlock() instanceof TrunkShellBlock) {
                        level.setBlock(p, replacement(s), 2);
                    }
                }
            }
        }
    }

    /** A trunk shell left without its core, found by a sweep around {@code centre} (called once at the end). */
    public static void sweepShells(ServerLevel level, BlockPos centre, int radius, int up) {
        for (BlockPos p : BlockPos.betweenClosed(centre.offset(-radius, -1, -radius), centre.offset(radius, up, radius))) {
            BlockState s = level.getBlockState(p);
            if (s.getBlock() instanceof TrunkShellBlock shell && shell.getMuseUnchecked(level, s, p) == null) {
                level.setBlock(p.immutable(), replacement(s), 2);
            }
        }
    }

    /** Rooty soil to its plain soil, no drop (the decay state, SoilBlock.java:203-205), flag 2. */
    public static void revertSoil(ServerLevel level, BlockPos soilPos) {
        BlockState state = level.getBlockState(soilPos);
        SoilBlock rooty = TreeHelper.getRooty(state);
        if (rooty != null) {
            level.setBlock(soilPos, rooty.getDecayBlockState(state, level, soilPos), 2);
        }
    }
}
