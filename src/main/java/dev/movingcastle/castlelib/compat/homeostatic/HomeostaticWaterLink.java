package dev.movingcastle.castlelib.compat.homeostatic;

import homeostatic.common.water.WaterInfo;
import homeostatic.network.IWater;
import homeostatic.platform.Services;
import net.minecraft.world.entity.player.Player;

import java.util.Optional;

/**
 * The only class of the water gate that names {@code homeostatic.*}; {@link HomeostaticWaterClient} loads it only with
 * Homeostatic present. Uses the water classes only, not the fork's castle API.
 */
final class HomeostaticWaterLink {
    private HomeostaticWaterLink() {
    }

    /** Water level / max, 0..1; -1 when the player has no water data. */
    static double level(Player player) {
        Optional<? extends IWater> data = Services.PLATFORM.getWaterCapabilty(player);
        if (data.isEmpty()) {
            return -1.0;
        }
        double w = (double) data.get().getWaterLevel() / WaterInfo.MAX_WATER_LEVEL;
        return Math.max(0.0, Math.min(1.0, w));
    }

    /** Touches the classes the reads need, so a missing one fails here once. */
    static boolean probe() {
        return WaterInfo.class != null && IWater.class != null && Services.class != null;
    }
}
