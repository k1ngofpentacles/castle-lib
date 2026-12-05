package dev.movingcastle.castlelib.client;

import com.mojang.logging.LogUtils;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.mixin.CastleLibMixinPlugin;
import dev.movingcastle.castlelib.client.rig.RigLayers;
import net.minecraft.client.model.geom.ModelLayers;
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
            // rig P1: opt the player layers in before the first resource reload bakes them (armour layers in P2)
            RigLayers.register(ModelLayers.PLAYER);
            RigLayers.register(ModelLayers.PLAYER_SLIM);
            RigLayers.register(ModelLayers.PLAYER_INNER_ARMOR); // rig P2: armour bends with the body
            RigLayers.register(ModelLayers.PLAYER_OUTER_ARMOR);
            RigLayers.register(ModelLayers.PLAYER_SLIM_INNER_ARMOR);
            RigLayers.register(ModelLayers.PLAYER_SLIM_OUTER_ARMOR);
            dev.movingcastle.castlelib.client.rig.RigPoses.init(); // rig P4a: the one pose-event listener, idle until a pose plays
            dev.movingcastle.castlelib.client.anim.AnimPlayer.init(); // animation batch 0: the clip stack's pose listener, idle until a clip plays
            dev.movingcastle.castlelib.client.rig.RigLookLean.init(); // canon T4 part A, PROVISIONAL(anatomical-lean): the lean's pose listener, idle until a player looks past 60 down
            dev.movingcastle.castlelib.client.anim.SneakWalk.init(); // canon T4 part B, PROVISIONAL(sneak-walk): the sneak walk's pose listener, idle until a player sneaks
            dev.movingcastle.castlelib.client.anim.AnimBuiltinStates.init(); // lq-214 P1: always, using_item, swing, passenger, and the state watcher's listeners (idle without state rows)
            dev.movingcastle.castlelib.client.anim.AnimSignalClient.init(); // animation batch 0 part C: signal, table and moveset kind payload handlers
            dev.movingcastle.castlelib.client.rig.BandPoseModifier.register(); // rig P4c: body-state band offsets, idle for FRESH
            dev.movingcastle.castlelib.client.stream.StreamPourClient.register(); // axe of the stream: placeholder tending pour, idle unless the axe is in use
            event.enqueueWork(() -> {
                dev.movingcastle.castlelib.keys.client.GateCheck.run();
                // Defining the class (no initialisation) runs the mixin transformer, so the plugin has judged the hook by now.
                try {
                    Class.forName(CastleLibMixinPlugin.RECIPE_DISPLAY_WIDGET, false, CastleLibClient.class.getClassLoader());
                } catch (Throwable t) {
                    LOGGER.warn("[castlelib] could not load {} to check the draw hook", CastleLibMixinPlugin.RECIPE_DISPLAY_WIDGET, t);
                }
                try {
                    Class.forName(CastleLibMixinPlugin.THAUMONOMICON_BROWSER_SCREEN, false, CastleLibClient.class.getClassLoader());
                } catch (Throwable t) {
                    LOGGER.warn("[castlelib] could not load {} to check the background hook", CastleLibMixinPlugin.THAUMONOMICON_BROWSER_SCREEN, t);
                }
                if (CastleLibMixinPlugin.backgroundHookApplied()) {
                    LOGGER.info("[castlelib] research backgrounds: hook applied");
                } else {
                    LOGGER.warn("[castlelib] research backgrounds: hook missing (Thaumaturge changed renderBackgroundLayers/blitLegacyBackground); registered tabs fall back to host tiling");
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
            dev.movingcastle.castlelib.physiology.BodyBand.clear();
            dev.movingcastle.castlelib.physiology.ConsumeBand.clear();
        }
    }
}
