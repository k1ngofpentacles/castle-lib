package dev.movingcastle.castlelib.compat.stream;

import com.leclowndu93150.thaumaturge.content.particle.BubbleParticleOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The replant at the end of an unmaking (part 2, task 3). Same species or nothing in the off hand: the felled tree's own
 * sapling, free. A different tree's seed or sapling in the off hand: soil, spacing and vis are all checked before anything is
 * charged, then the vis is paid, the new tree planted and one off-hand item used; on any refusal the felled tree's own
 * sapling goes in, the off hand is kept, and the site fizzles (sound and a puff, no HUD, no chat).
 */
public final class StreamReplant {
    private StreamReplant() {
    }

    /** @param wanted the species of the off-hand item recorded at the start (null = none); @param offItem its item, to take one on success */
    public static void plant(ServerLevel level, Player player, StreamPlan plan, ResourceLocation wanted, Item offItem) {
        BlockPos site = plan.base();
        if (wanted != null) {
            float vis = StreamTiers.replantVis(StreamTiers.tierOf(wanted));
            // check() includes StreamVis.canPay; plant, then charge in the same tick, so a failed plant never costs vis (triage row 1)
            boolean ok = StreamPlanting.check(level, site, wanted, player, vis) == StreamPlanting.Refusal.NONE
                    && StreamPlanting.plant(level, site, wanted) && StreamVis.payAll(level, site, vis, player);
            if (ok) {
                ItemStack off = player == null ? ItemStack.EMPTY : player.getOffhandItem();
                if (!off.isEmpty() && off.is(offItem)) {
                    off.shrink(1);
                }
                return;
            }
            plantOwn(level, plan);
            fizzle(level, site);
            return;
        }
        plantOwn(level, plan);
    }

    /** The felled tree's own sapling, free. */
    private static void plantOwn(ServerLevel level, StreamPlan plan) {
        BlockPos site = plan.base();
        if (plan.species() != null) {
            StreamPlanting.plant(level, site, plan.species());
        } else if (plan.saplingItem() != null) {
            Item item = BuiltInRegistries.ITEM.get(plan.saplingItem());
            var species = StreamTiers.speciesForItem(new ItemStack(item));
            if (species.isPresent() && StreamPlanting.plant(level, site, species.get())) {
                return;
            }
            if (item instanceof BlockItem bi) {
                StreamPlanting.plantVanilla(level, site, bi.getBlock());
            }
        }
    }

    private static void fizzle(ServerLevel level, BlockPos site) {
        // LOOK: placeholder, chief owns the look
        level.playSound(null, site, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.6F, 1.0F);
        level.sendParticles(new BubbleParticleOptions(0x9FB8C8, 0.8F, 0.4F, 20, 0.02F, false),
                site.getX() + 0.5, site.getY() + 0.3, site.getZ() + 0.5, 8, 0.25, 0.15, 0.25, 0.02);
    }
}
