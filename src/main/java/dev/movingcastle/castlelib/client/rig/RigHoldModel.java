package dev.movingcastle.castlelib.client.rig;

import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * PROVISIONAL(c80-hand-frame) (lq-406 G3b, brief castle-lib-g3b-shield-block-face): one display for a held item whose hold is on the forearm.
 * Vanilla's {@code shield_blocking.json} has its own third-person display, which moves the plate off the strapped forearm while blocking; on the
 * hold path the item's place is the hold's job, so the item is drawn from the BASE model (no override resolved: the {@code shield.json} display).
 *
 * <p>{@code ItemInHandRenderer.renderItem} (both views' draw: the third person's layer and the own view's c80 draw call it with a
 * {@code THIRD_PERSON_*_HAND} context) sets {@link #base} for the duration of its {@code renderStatic}; {@code ItemRenderer.getModel} answers the
 * base model while it is set. Client thread only; one comparison and one table lookup per held item drawn, nothing allocated.
 */
public final class RigHoldModel {
    private static boolean base;

    private RigHoldModel() {
    }

    /** True while the held item being drawn must use its base model. */
    public static boolean base() {
        return base;
    }

    /** Called as a held item's draw starts: true for a third-person-hand context and a forearm hold. */
    public static void begin(ItemDisplayContext context, ItemStack stack) {
        base = (context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND || context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND)
                && !stack.isEmpty() && RigHoldTable.holdFor(stack).forearm();
    }

    public static void end() {
        base = false;
    }
}
