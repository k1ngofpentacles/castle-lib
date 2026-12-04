package dev.movingcastle.castlelib.anim;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;

/**
 * A small read-only view of a body for binding rows (lq-214 P1): the two hands' stacks and the item use. Pure, so a test fills
 * it by hand and the client fills one reusable instance from a {@code LivingEntity} (no allocation per match). The pose and
 * the view are passed to {@link BindingTable} beside it.
 */
public interface BodyView {
    /** Hand index for the main hand. */
    int MAIN = 0;
    /** Hand index for the off hand. */
    int OFF = 1;

    /** The stack in a hand ({@link #MAIN} or {@link #OFF}); never null (an empty stack for an empty hand). */
    ItemStack held(int hand);

    /** The hand using an item now ({@link #MAIN} or {@link #OFF}), or -1 when not using one. */
    int usedHand();

    /** How many ticks the item has been in use (0 when not using). */
    int useTicks();

    /** The used item's use animation, or null when not using an item. */
    UseAnim useAnim();

    /** lq-378: true while the entity holds the hold-signal {@code signal} (for {@code held} / {@code not_held} rows); the default answers "not held". */
    default boolean holds(net.minecraft.resources.ResourceLocation signal) {
        return false;
    }
}
