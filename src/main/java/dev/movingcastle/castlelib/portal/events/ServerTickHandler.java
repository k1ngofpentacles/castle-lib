package dev.movingcastle.castlelib.portal.events;

import dev.movingcastle.castlelib.portal.PortalBootstrap;
import dev.movingcastle.castlelib.portal.PortalIds;
import dev.movingcastle.castlelib.portal.config.AeroPortalsConfig;
import dev.movingcastle.castlelib.portal.core.OnboardPortalJump;
import dev.movingcastle.castlelib.portal.core.PortalDetector;
import dev.movingcastle.castlelib.portal.core.PortalTeleport;
import dev.movingcastle.castlelib.portal.core.TeleportJournal;
import dev.movingcastle.castlelib.portal.core.ShipRecovery;
import dev.movingcastle.castlelib.portal.core.VoidFallGuard;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class ServerTickHandler {
    private static long tick = 0L;

    private ServerTickHandler() {}

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        if (!PortalBootstrap.sableLoaded) return;
        TeleportJournal.replayPending(event.getServer());
    }

    @SubscribeEvent
    public static void onServerTickPost(ServerTickEvent.Post event) {
        if (!PortalBootstrap.sableLoaded) return;

        MinecraftServer server = event.getServer();
        PortalTeleport.DeferredClientSyncs.tick(server.getTickCount());
        PortalTeleport.DeferredVelocityRestores.tick(server.getTickCount());
        PortalTeleport.DeferredRiderSettles.tick(server.getTickCount());
        ShipRecovery.tick(server);

        long t = ++tick;
        int interval = AeroPortalsConfig.SCAN_INTERVAL_TICKS.get();
        if (t % interval != 0) return;

        for (ServerLevel level : server.getAllLevels()) {
            VoidFallGuard.scan(level);
            PortalDetector.scan(level);
            OnboardPortalJump.scan(level);
        }
    }
}
