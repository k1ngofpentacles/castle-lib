package dev.movingcastle.castlelib.compat.stream.tend.dt;

import com.dtteam.dynamictrees.block.sapling.DynamicSaplingBlock;
import com.dtteam.dynamictrees.tree.TreeHelper;
import dev.movingcastle.castlelib.compat.stream.dt.DtPlanting;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** Every Dynamic Trees call of tending. Load only when Dynamic Trees is present. */
public final class DtTend {
    private DtTend() {
    }

    /** The species of a DT sapling block, empty for any other block. */
    public static Optional<ResourceLocation> saplingSpecies(BlockState state) {
        if (state.getBlock() instanceof DynamicSaplingBlock s && s.getSpecies().isValid()) {
            return Optional.of(s.getSpecies().getRegistryName());
        }
        return Optional.empty();
    }

    /** Step 1: sapling to young tree ({@code Species.transitionToTree}, Species.java:760). */
    public static boolean transition(Level level, BlockPos sapling, ResourceLocation species) {
        return DtPlanting.species(species).map(s -> s.transitionToTree(level, sapling)).orElse(false);
    }

    /** True when the branch at {@code base} stands on rooty soil of {@code species}. */
    public static boolean isTreeOf(Level level, BlockPos base, ResourceLocation species) {
        return TreeHelper.isBranch(level.getBlockState(base))
                && DtPlanting.speciesIdAt(level, base.below()).map(species::equals).orElse(false);
    }

    /** The base trunk radius: the branch directly above the rooty soil. */
    public static int radius(Level level, BlockPos base) {
        return TreeHelper.getRadius(level, base);
    }

    /** One growth pulse of the tree rooted below {@code base} (TreeHelper.java:37). */
    public static void pulse(Level level, BlockPos base) {
        TreeHelper.growPulse(level, base.below());
    }

    /**
     * The base of the tree a branch at {@code pos} belongs to, found by walking straight down over branches to the one that
     * stands on rooty soil; null when none within 64 blocks (client placeholder; not an analysis).
     */
    public static BlockPos baseOf(Level level, BlockPos pos) {
        if (!TreeHelper.isBranch(level.getBlockState(pos))) {
            return null;
        }
        BlockPos.MutableBlockPos c = pos.mutable();
        for (int i = 0; i < 64; i++) {
            BlockState below = level.getBlockState(c.below());
            if (TreeHelper.isRooty(below)) {
                return c.immutable();
            }
            if (!TreeHelper.isBranch(below)) {
                return null;
            }
            c.move(0, -1, 0);
        }
        return null;
    }

    public static boolean isSapling(BlockState state) {
        return state.getBlock() instanceof DynamicSaplingBlock;
    }
}
