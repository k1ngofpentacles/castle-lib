package dev.movingcastle.castlelib.compat.homeostatic;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.physiology.Physiology;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Common setup: installs {@link HomeostaticBodyEnvironment} into the physiology when Homeostatic (the castle fork) is loaded.
 * Names no Homeostatic class; the link is reached only after the checks.
 */
@EventBusSubscriber(modid = CastleLib.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class HomeostaticPhysiologySetup {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");

    private HomeostaticPhysiologySetup() {
    }

    @SubscribeEvent
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        if (!HomeostaticClimate.isHomeostaticPresent() || !HomeostaticLink.available()) {
            return;
        }
        event.enqueueWork(() -> {
            Physiology.setEnvironment(new HomeostaticBodyEnvironment());
            LOGGER.info("Castle Lib: Homeostatic body environment installed (core temperature, water)");
        });
    }
}
