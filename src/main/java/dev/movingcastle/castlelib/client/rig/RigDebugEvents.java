package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.CastleLib;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/** Game-bus wiring of {@link RigDebug}: the dump's frame counter and one-second flush, and closing the file on logout. */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class RigDebugEvents {
    private RigDebugEvents() {
    }

    @SubscribeEvent
    public static void onFrame(RenderFrameEvent.Pre event) {
        RigDebug.onFrame();
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        RigDebug.closeDump();
        RigMeshCache.clearAll(); // rig P2: the per-entity mesh caches key by entity id, which a new world reuses
        RigPose.clearSelfCollisionCache(); // lq-49: keyed by entity id too
        PoseStates.clear(); // rig P4b: the per-source state caches key by entity id too
    }
}
