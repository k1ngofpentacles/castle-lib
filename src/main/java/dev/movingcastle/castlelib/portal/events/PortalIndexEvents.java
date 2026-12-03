package dev.movingcastle.castlelib.portal.events;

import dev.movingcastle.castlelib.portal.core.PortalIndex;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Keeps the portal index in step with chunk and level lifecycle. Registered from {@code PortalBootstrap.init}. */
public final class PortalIndexEvents {
    private PortalIndexEvents() {}

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (!PortalIndex.isActive()) return;
        if (event.getLevel() instanceof ServerLevel level) PortalIndex.onChunkUnload(level, event.getChunk().getPos());
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) PortalIndex.onLevelUnload(level);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        PortalIndex.clearAll();
    }
}
