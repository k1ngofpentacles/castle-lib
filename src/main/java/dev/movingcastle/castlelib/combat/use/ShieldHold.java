package dev.movingcastle.castlelib.combat.use;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;

/**
 * lq-380 (USER decisions.md:748, "Keep the shield up"): a blocking shield stays in view in survival. A block costs the shield
 * durability; the changed stack reaches the client as a new stack, and Minecraft's own hand view then dips the shield out and back
 * (about 4 ticks: {@code ItemInHandRenderer.tick} asks {@code ClientHooks.shouldCauseReequipAnimation}). The dip is skipped when the
 * only change is more damage on the item the player is blocking with, in the same hand and slot. A real swap, a broken shield (the hand
 * empties), a repair (less damage) or any change outside blocking still dips. Pure: the hand mixin asks it, a server test proves it.
 */
public final class ShieldHold {
    private ShieldHold() {
    }

    /**
     * Whether {@code to} is {@code from} after a hit: the same item and count, more damage, every other component equal. Copies the
     * two stacks only when the damage differs (a block hit), never on a quiet tick.
     */
    public static boolean onlyDamageRose(ItemStack from, ItemStack to) {
        if (from.isEmpty() || to.isEmpty() || from.getItem() != to.getItem() || from.getCount() != to.getCount()
                || to.getDamageValue() <= from.getDamageValue()) {
            return false;
        }
        ItemStack a = from.copy();
        ItemStack b = to.copy();
        a.setDamageValue(0);
        b.setDamageValue(0);
        return ItemStack.isSameItemSameComponents(a, b);
    }

    /**
     * Whether the re-equip dip of {@code hand} is skipped: {@code entity} is blocking (use animation BLOCK) with that hand, and the
     * hand's stack changed from {@code from} to {@code to} by damage alone. The caller checks that the selected slot did not change.
     */
    public static boolean keepsUp(LivingEntity entity, InteractionHand hand, ItemStack from, ItemStack to) {
        return entity.isUsingItem() && entity.getUsedItemHand() == hand && from != to
                && to.getUseAnimation() == UseAnim.BLOCK && onlyDamageRose(from, to);
    }
}
