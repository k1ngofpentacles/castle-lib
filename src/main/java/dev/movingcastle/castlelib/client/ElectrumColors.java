package dev.movingcastle.castlelib.client;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.content.ElectrumContent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

/** Electrum looks like vanilla gold with one pale tint (no texture files of our own). */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class ElectrumColors {
    /** The one tint (ARGB, opaque). */
    public static final int TINT = 0xFFFFE9A0;

    /** The look switch, kept in step with LOOK in tools/gen_electrum.py: true = own sprites (no tint, nothing registered). */
    public static final boolean SPRITES_LOOK = false;

    private ElectrumColors() {
    }

    @SubscribeEvent
    public static void items(RegisterColorHandlersEvent.Item event) {
        if (SPRITES_LOOK || !dev.movingcastle.castlelib.feature.CastleLibFeatures.enabled(dev.movingcastle.castlelib.feature.Feature.ELECTRUM)) {
            return;
        }
        event.register((stack, index) -> index == 0 ? TINT : -1,
                ElectrumContent.INGOT.get(), ElectrumContent.NUGGET.get(), ElectrumContent.BLOCK_ITEM.get());
    }

    @SubscribeEvent
    public static void blocks(RegisterColorHandlersEvent.Block event) {
        if (SPRITES_LOOK || !dev.movingcastle.castlelib.feature.CastleLibFeatures.enabled(dev.movingcastle.castlelib.feature.Feature.ELECTRUM)) {
            return;
        }
        event.register((state, level, pos, index) -> index == 0 ? TINT : -1, ElectrumContent.BLOCK.get());
    }
}
