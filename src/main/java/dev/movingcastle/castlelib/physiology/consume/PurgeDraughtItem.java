package dev.movingcastle.castlelib.physiology.consume;

import java.util.List;

import dev.movingcastle.castlelib.physiology.BodyBlood;
import dev.movingcastle.castlelib.physiology.BodyRestore;
import dev.movingcastle.castlelib.physiology.restore.RestoreVerb;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

/**
 * The Purge Draught (part 2c2, §9.4.1a): verb {@code ends_infection}. While the gut infection is in its illness, drinking it
 * ends the course now and starts 3 game days of immunity ({@link BodyBlood#endsInfection}); the bottle is used up, a glass
 * bottle comes back, and the price is charged from data: the consumable row's {@code food} (negative = hunger) and the
 * {@code magic_costs} row of the row's {@code magic_kind} (fatigue). Drunk while well (or still incubating), it does nothing
 * and is not used up. The client never predicts the use: the server's slot sync shows the result.
 */
public final class PurgeDraughtItem extends Item {
    /** Vanilla potion use time. */
    public static final int USE_TICKS = 32;

    public PurgeDraughtItem(Properties properties) {
        super(properties);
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
        if (!BodyBlood.endsInfection(player)) {
            return stack;
        }
        charge(player, stack);
        CriteriaTriggers.CONSUME_ITEM.trigger(player, stack);
        player.awardStat(Stats.ITEM_USED.get(this));
        if (player.hasInfiniteMaterials()) {
            return stack;
        }
        stack.shrink(1);
        if (stack.isEmpty()) {
            return new ItemStack(Items.GLASS_BOTTLE);
        }
        ItemStack bottle = new ItemStack(Items.GLASS_BOTTLE);
        if (!player.getInventory().add(bottle)) {
            player.drop(bottle, false);
        }
        return stack;
    }

    /** The row's price: hunger from {@code food} (negative), fatigue from the {@code magic_costs} row of its kind. */
    private static void charge(ServerPlayer player, ItemStack stack) {
        Consumable c = Consumables.forStack(stack);
        if (c == null) {
            return;
        }
        if (c.food() < 0) {
            FoodData food = player.getFoodData();
            food.setFoodLevel(Math.max(0, food.getFoodLevel() + c.food()));
            food.setSaturation(Math.min(food.getSaturationLevel(), food.getFoodLevel()));
        }
        MagicCosts.MagicCost cost = c.magicKind() == null ? null : MagicCosts.forKind(c.magicKind());
        if (cost != null && cost.fatigue() > 0) {
            BodyRestore.apply(player, List.of(new RestoreVerb.Fatigue(cost.fatigue())), 1.0);
        }
    }
}
