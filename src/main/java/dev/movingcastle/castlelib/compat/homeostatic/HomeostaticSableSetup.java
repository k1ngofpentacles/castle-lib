package dev.movingcastle.castlelib.compat.homeostatic;

import dev.movingcastle.castlelib.CastleLib;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

/**
 * Common setup: puts Sable ships into Homeostatic's climate when both mods are loaded. Names neither mod's classes, so it loads
 * without them; the classes that do are reached only after the checks.
 */
@EventBusSubscriber(modid = CastleLib.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class HomeostaticSableSetup {
    private HomeostaticSableSetup() {
    }

    @SubscribeEvent
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        if (!HomeostaticClimate.isHomeostaticPresent() || !ModList.get().isLoaded("sable")) {
            return;
        }
        event.enqueueWork(SableClimateRegistration::register);
    }
}
