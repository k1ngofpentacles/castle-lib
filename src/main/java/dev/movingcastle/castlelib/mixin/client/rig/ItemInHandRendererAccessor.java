package dev.movingcastle.castlelib.mixin.client.rig;

import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * One-pass own body, part 2b item 2: the stacks {@code ItemInHandRenderer} CACHES for the hand pass ({@code tick} :562-592 moves them to the player's
 * stacks only once the equip dip has run, about 3 ticks after a swap). {@code RenderHandEvent}, vanilla's hand pass and the takeover mods all draw these,
 * so the own-body hand split keys on them too: the body and the hand pass then agree on every frame of a swap.
 */
@Mixin(value = ItemInHandRenderer.class, remap = false)
public interface ItemInHandRendererAccessor {
    @Accessor("mainHandItem")
    ItemStack castlelib$mainHandItem();

    @Accessor("offHandItem")
    ItemStack castlelib$offHandItem();
}
