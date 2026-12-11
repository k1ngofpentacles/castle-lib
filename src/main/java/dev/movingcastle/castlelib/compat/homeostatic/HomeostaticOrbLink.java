package dev.movingcastle.castlelib.compat.homeostatic;

import homeostatic.config.ConfigHandler;
import homeostatic.network.ITemperature;
import homeostatic.platform.Services;
import homeostatic.util.ClientGameModeHelper;
import net.minecraft.world.entity.player.Player;

import java.util.Optional;

/**
 * The only class of the temperature orb's gate that names {@code homeostatic.*}; {@link HomeostaticOrbClient} loads it only
 * with Homeostatic present. Reads what Homeostatic's own globe reads ({@code TemperatureGlobeOverlay}).
 */
final class HomeostaticOrbLink {
    private HomeostaticOrbLink() {
    }

    /** Homeostatic's own conditions for drawing its HUD (GameOverlayEventHandler.onHudRender): config loaded, not creative/spectator/vampire. */
    static boolean shouldDraw() {
        return ConfigHandler.loaded && ClientGameModeHelper.shouldLoad();
    }

    /** Writes core and local temperature (MC units) into {@code out[0..1]}; false when the player has no temperature data. */
    static boolean read(Player player, double[] out) {
        Optional<? extends ITemperature> data = Services.PLATFORM.getTemperatureData(player);
        if (data.isEmpty()) {
            return false;
        }
        out[0] = data.get().getCoreTemperature();
        out[1] = data.get().getLocalTemperature();
        return true;
    }

    /** Touches the classes the reads need, so a missing one fails here once. */
    static boolean probe() {
        return ITemperature.class != null && Services.class != null && ConfigHandler.class != null && ClientGameModeHelper.class != null;
    }
}
