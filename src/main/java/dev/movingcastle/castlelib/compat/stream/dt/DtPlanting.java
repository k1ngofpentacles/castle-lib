package dev.movingcastle.castlelib.compat.stream.dt;

import com.dtteam.dynamictrees.block.sapling.DynamicSaplingBlock;
import com.dtteam.dynamictrees.block.soil.SoilBlock;
import com.dtteam.dynamictrees.item.Seed;
import com.dtteam.dynamictrees.tree.TreeHelper;
import com.dtteam.dynamictrees.tree.species.Species;
import com.leclowndu93150.thaumaturge.registry.TTBlocks;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** Every Dynamic Trees call of the stream's planting rules. Load only when Dynamic Trees is present. */
public final class DtPlanting {
    public static final ResourceLocation SILVERWOOD = ResourceLocation.fromNamespaceAndPath("thaumaturge", "silverwood");
    /** Silverwood spacing, from Thaumaturge's own natural rule (SilverwoodTrunkPlacer.nearAnotherSilverwood, :146-160): 12 across, 8 below, height + 8 above. */
    public static final int SPACING_RADIUS = 12;
    public static final int SPACING_BELOW = 8;
    public static final int SPACING_ABOVE = 8;
    /** The tree height used for the spacing column. A fixed 16 (the species' real height is not known before it grows). */
    public static final int SPACING_HEIGHT = 16;

    private DtPlanting() {
    }

    public static Optional<Species> species(ResourceLocation id) {
        Species s = Species.REGISTRY.get(id);
        return s.isValid() ? Optional.of(s) : Optional.empty();
    }

    /** The species of the tree rooted at {@code rootPos} (the rooty soil block). */
    public static Optional<Species> speciesAt(Level level, BlockPos rootPos) {
        BlockState state = level.getBlockState(rootPos);
        SoilBlock rooty = TreeHelper.getRooty(state);
        if (rooty == null) {
            return Optional.empty();
        }
        Species s = rooty.getSpecies(state, level, rootPos);
        return s.isValid() ? Optional.of(s) : Optional.empty();
    }

    public static Optional<ResourceLocation> speciesIdAt(Level level, BlockPos rootPos) {
        return speciesAt(level, rootPos).map(Species::getRegistryName);
    }

    /** DT seed, then DT's sapling-replacer map (primitive saplings DT swaps for its own). */
    public static Optional<ResourceLocation> speciesIdOfItem(ItemStack stack) {
        if (stack.getItem() instanceof Seed seed) {
            return validId(seed.getSpecies());
        }
        if (stack.getItem() instanceof BlockItem bi) {
            if (bi.getBlock() instanceof DynamicSaplingBlock dsb) {
                return validId(dsb.getSpecies());
            }
            return validId(DynamicSaplingBlock.SAPLING_REPLACERS.get(bi.getBlock()));
        }
        return Optional.empty();
    }

    private static Optional<ResourceLocation> validId(Species s) {
        return s != null && s.isValid() ? Optional.of(s.getRegistryName()) : Optional.empty();
    }

    /** The sapling's own soil test (DT's {@code canSaplingStay}: free above, no branch or sapling beside, acceptable soil below). */
    public static boolean soilOk(Level level, BlockPos site, Species species) {
        return DynamicSaplingBlock.canSaplingStay(level, species, site);
    }

    /** True when another silverwood log stands in the spacing column around {@code site} (the site's own column excluded, as in Thaumaturge's rule). */
    public static boolean silverwoodNear(Level level, BlockPos site) {
        Species silver = species(SILVERWOOD).orElse(null);
        var family = silver == null ? null : silver.getFamily();
        net.minecraft.world.level.block.Block log = TTBlocks.LOG_SILVERWOOD.get();
        BlockPos.MutableBlockPos c = new BlockPos.MutableBlockPos();
        for (int dy = -SPACING_BELOW; dy <= SPACING_HEIGHT + SPACING_ABOVE; dy++) {
            for (int dx = -SPACING_RADIUS; dx <= SPACING_RADIUS; dx++) {
                for (int dz = -SPACING_RADIUS; dz <= SPACING_RADIUS; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    c.setWithOffset(site, dx, dy, dz);
                    BlockState s = level.getBlockState(c);
                    if (s.isAir()) {
                        continue;
                    }
                    if (s.is(log)) {
                        return true;
                    }
                    if (family != null) {
                        var branch = TreeHelper.getBranch(s);
                        if (branch != null && branch.getFamily() == family) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    /** The species' own sapling placement (Species.plantSapling, Species.java:714-724). */
    public static boolean plant(Level level, BlockPos site, Species species) {
        return species.plantSapling(level, site, false);
    }

    public static ResourceLocation itemKey(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem());
    }
}
