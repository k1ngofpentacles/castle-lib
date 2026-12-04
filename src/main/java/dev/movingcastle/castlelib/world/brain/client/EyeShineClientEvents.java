package dev.movingcastle.castlelib.world.brain.client;

import dev.movingcastle.castlelib.CastleLib;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

/** lq-333 p2c: the eye-shine store is emptied on logout and when a client level goes away (a dimension change). */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class EyeShineClientEvents {
    private EyeShineClientEvents() {
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        EyeShineClient.clear();
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            EyeShineClient.clear();
        }
    }
}
