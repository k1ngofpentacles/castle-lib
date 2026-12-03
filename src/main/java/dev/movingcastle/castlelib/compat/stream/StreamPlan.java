package dev.movingcastle.castlelib.compat.stream;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

/**
 * What the unmaking chop found, free of Dynamic Trees and Sable Trees types so {@link StreamJobs} stays gate-free.
 *
 * @param base        where the sapling goes (the trunk base; for a Dynamic Trees tree the block above the rooty soil)
 * @param species     the felled tree's Dynamic Trees species id, or null (a non-DT tree)
 * @param saplingItem the felled tree's own sapling item for a non-DT tree, or null (none known: no seed, no plant)
 * @param soil        the rooty soil of a DT tree, or null
 * @param entries     every block to remove (order is fixed by {@link StreamJobs#start})
 * @param wood        DT wood drops, read once from the whole-tree volume (empty for a non-DT tree, whose logs drop per block)
 * @param seed        the one seed of the felled tree (DT), or empty (a non-DT tree's seed is its sapling item)
 */
public record StreamPlan(BlockPos base, ResourceLocation species, ResourceLocation saplingItem, BlockPos soil,
                         List<Entry> entries, List<ItemStack> wood, ItemStack seed) {
    public enum Kind { LEAF, LOG, DT_BRANCH }

    /** A block to remove, with the block it was when planned (a changed block is left alone). */
    public record Entry(BlockPos pos, Block block, Kind kind) {
    }

    public boolean dt() {
        return soil != null;
    }
}
