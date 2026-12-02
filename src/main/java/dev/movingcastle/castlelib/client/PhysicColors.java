package dev.movingcastle.castlelib.client;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.content.PhysicContent;
import dev.movingcastle.castlelib.content.WineContent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.model.DynamicFluidContainerModel;

/**
 * The Purge Draught on vanilla potion art by reference (part 2c2): layer 0 {@code minecraft:item/potion_overlay} takes the
 * tint, layer 1 {@code minecraft:item/potion} (the bottle) stays as drawn. No texture files of our own.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class PhysicColors {
    /** PROVISIONAL(physiology-consumption-purge-tint): a murky bile green (ARGB, opaque). */
    public static final int PURGE_TINT = 0xFF6B7A2E;

    /** PROVISIONAL(physiology-consumption-wine-tint): classic wine red (part 2c4). */
    public static final int WINE_TINT = 0xFF722F37;
    /** PROVISIONAL(physiology-consumption-wine-tint): a darker amber-red for the fortified wine (part 2c4). */
    public static final int FORTIFIED_TINT = 0xFF6A2A12;

    private PhysicColors() {
    }

    @SubscribeEvent
    public static void items(RegisterColorHandlersEvent.Item event) {
        event.register((stack, index) -> index == 0 ? PURGE_TINT : -1, PhysicContent.PURGE_DRAUGHT.get());
        event.register((stack, index) -> index == 0 ? WINE_TINT : -1, WineContent.WINE_BOTTLE.get());
        event.register((stack, index) -> index == 0 ? FORTIFIED_TINT : -1, WineContent.FORTIFIED_BOTTLE.get());
        // buckets: NeoForge fluid_container models take the fluid tint only through this handler (0.7.5.5)
        event.register(new DynamicFluidContainerModel.Colors(), WineContent.WINE_BUCKET.get(), WineContent.FORTIFIED_BUCKET.get());
    }
}
