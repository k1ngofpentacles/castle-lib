package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.CastleLib;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * The vertical field of view the world is really projected with (castle-lib 0.9.6.7, step B review 1): the last {@code ViewportEvent.ComputeFov} value of a
 * frame that used the configured fov (the world pass, not the hand pass), after every listener has had its say (lowest priority). It already holds the sprint
 * and Speed widening, the water scale and the death zoom. {@code GameRenderer.renderLevel} sets the camera before it asks for the fov, so the number the
 * camera sees is the previous frame's. Client thread only; one double.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class ProjectionFov {
    private static double last = Double.NaN;

    private ProjectionFov() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onFov(ViewportEvent.ComputeFov event) {
        if (event.usedConfiguredFov()) last = event.getFOV();
    }

    /** The last projection fov in degrees, or {@code fallback} before the first frame. */
    public static double get(double fallback) {
        return Double.isNaN(last) || last <= 0.0 ? fallback : last;
    }
}
