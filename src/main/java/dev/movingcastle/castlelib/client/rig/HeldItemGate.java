package dev.movingcastle.castlelib.client.rig;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.ItemAbilities;

/**
 * Anti-clipping guard gate (lq-292, part G of lq-342). The guard ({@link RigSelfCollision}) tests one pair kind: a held
 * item through the holder's own head. So the call site pays for it only when a hand holds a stack that
 * {@code ItemInHandLayer} would draw. Pure (no client class): two stack checks per frame when both hands are empty.
 */
public final class HeldItemGate {
    private HeldItemGate() {
    }

    /** The table: a stack is drawn in the hand unless it is empty or a scoped spyglass ({@code PlayerItemInHandLayer} :42). */
    public static boolean draws(boolean empty, boolean scopedSpyglass) {
        return !empty && !scopedSpyglass;
    }

    /** A scoped spyglass is drawn at the head, not in the hand. */
    public static boolean scoped(LivingEntity entity, ItemStack stack) {
        return stack.canPerformAction(ItemAbilities.SPYGLASS_SCOPE) && entity.getUseItem() == stack && entity.swingTime == 0;
    }

    /** True when {@code stack} is drawn in a hand of {@code entity} (empty is checked first, nothing else is read for it). */
    public static boolean draws(LivingEntity entity, ItemStack stack) {
        return !stack.isEmpty() && draws(false, scoped(entity, stack));
    }

    /** True when either hand holds a drawn item: the guard runs. */
    public static boolean any(LivingEntity entity, ItemStack main, ItemStack off) {
        return draws(entity, main) || draws(entity, off);
    }

    /** {@link #any} for the entity's own hands. */
    public static boolean any(LivingEntity entity) {
        return any(entity, entity.getMainHandItem(), entity.getOffhandItem());
    }
}
