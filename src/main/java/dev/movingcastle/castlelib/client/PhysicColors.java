package dev.movingcastle.castlelib.client;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.content.PhysicContent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

/**
 * The Purge Draught on vanilla potion art by reference (part 2c2): layer 0 {@code minecraft:item/potion_overlay} takes the
 * tint, layer 1 {@code minecraft:item/potion} (the bottle) stays as drawn. No texture files of our own.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class PhysicColors {
    /** PROVISIONAL(physiology-consumption-purge-tint): a murky bile green (ARGB, opaque). */
    public static final int PURGE_TINT = 0xFF6B7A2E;

    private PhysicColors() {
    }

    @SubscribeEvent
    public static void items(RegisterColorHandlersEvent.Item event) {
        event.register((stack, index) -> index == 0 ? PURGE_TINT : -1, PhysicContent.PURGE_DRAUGHT.get());
    }
}
