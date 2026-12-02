package dev.movingcastle.castlelib.physiology.consume;

import java.util.List;

import dev.movingcastle.castlelib.content.WineContent;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

/**
 * A bottle of wine or fortified wine (part 2c4, §9.9): four swigs, each one glass. The swigs left are the data component
 * {@link WineContent#SWIGS} (absent = full). A swig is one completed use; the alcohol is the row's {@code ethanol_g}, taken by
 * {@code Consumables} at the use's Finish event (which, when the body refuses the drink, restores the pre-use copy, so a
 * refused swig costs nothing). The last swig returns a glass bottle. Creative players lose nothing.
 */
public final class WineBottleItem extends Item {
    /** Vanilla potion use time. */
    public static final int USE_TICKS = 32;

    public WineBottleItem(Properties properties) {
        super(properties);
    }

    /** Swigs left in the stack (a stack with no component is full). */
    public static int swigsLeft(ItemStack stack) {
        return stack.getOrDefault(WineContent.SWIGS.get(), WineContent.SWIGS_FULL);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return USE_TICKS;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.DRINK;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        return ItemUtils.startUsingInstantly(level, player, hand);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (level.isClientSide() || !(entity instanceof ServerPlayer player)) {
            return stack;
        }
        CriteriaTriggers.CONSUME_ITEM.trigger(player, stack);
        player.awardStat(Stats.ITEM_USED.get(this));
        if (player.hasInfiniteMaterials()) {
            return stack;
        }
        int left = swigsLeft(stack) - 1;
        if (left <= 0) {
            return new ItemStack(Items.GLASS_BOTTLE);
        }
        stack.set(WineContent.SWIGS.get(), left);
        return stack;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.castlelib.wine_bottle.swigs", swigsLeft(stack), WineContent.SWIGS_FULL)
                .withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
