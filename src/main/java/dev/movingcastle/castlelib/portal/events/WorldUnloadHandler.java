package dev.movingcastle.castlelib.portal.events;

import dev.movingcastle.castlelib.portal.PortalBootstrap;
import dev.movingcastle.castlelib.portal.PortalIds;
import dev.movingcastle.castlelib.portal.core.PortalCooldown;
import dev.movingcastle.castlelib.portal.core.VoidFallGuard;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

public final class WorldUnloadHandler {
    private WorldUnloadHandler() {}

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        PortalCooldown.clear();
        VoidFallGuard.clear();
    }
}
