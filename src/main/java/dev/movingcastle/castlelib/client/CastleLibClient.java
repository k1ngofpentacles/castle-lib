package dev.movingcastle.castlelib.client;

import com.mojang.logging.LogUtils;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.mixin.CastleLibMixinPlugin;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import org.slf4j.Logger;

/** Client wiring: drop the creature caches on logout, and say once whether the draw hook applied. */
public final class CastleLibClient {
    private static final Logger LOGGER = LogUtils.getLogger();

    private CastleLibClient() {
    }

    @EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
    public static final class ModBus {
        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> {
                // Defining the class (no initialisation) runs the mixin transformer, so the plugin has judged the hook by now.
                try {
                    Class.forName(CastleLibMixinPlugin.RECIPE_DISPLAY_WIDGET, false, CastleLibClient.class.getClassLoader());
                } catch (Throwable t) {
                    LOGGER.warn("[castlelib] could not load {} to check the draw hook", CastleLibMixinPlugin.RECIPE_DISPLAY_WIDGET, t);
                }
                if (CastleLibMixinPlugin.drawHookApplied()) {
                    LOGGER.info("[castlelib] creature cells: draw hook applied");
                } else {
                    LOGGER.info("[castlelib] creature cells: draw hook NOT applied (Thaumaturge changed); construct pages still render, creatures are absent");
                }
            });
        }
    }

    @EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
    public static final class GameBus {
        @SubscribeEvent
        public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
            ConstructEntities.clearCaches();
        }
    }
}
