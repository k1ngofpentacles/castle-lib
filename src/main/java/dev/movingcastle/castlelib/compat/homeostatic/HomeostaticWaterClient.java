package dev.movingcastle.castlelib.compat.homeostatic;

import net.minecraft.world.entity.player.Player;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client-safe gate for the HUD's water instrument. Without Homeostatic nothing beyond one boolean test runs and no
 * Homeostatic class is touched. With it, {@link HomeostaticWaterLink} reads the client player's water level; a
 * {@link LinkageError} is caught once, logged once, and the instrument then stays hidden.
 */
public final class HomeostaticWaterClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    /** Null until first asked (ModList is not ready at class load in tests); then fixed. */
    private static Boolean loaded;
    private static boolean failed;

    private HomeostaticWaterClient() {
    }

    private static boolean loaded() {
        if (loaded == null) {
            ModList list = ModList.get();
            if (list == null) {
                return false;
            }
            loaded = list.isLoaded("homeostatic");
        }
        return loaded;
    }

    /** True when Homeostatic is loaded and its water classes link. Cheap after the first call. */
    public static boolean available() {
        if (failed || !loaded()) {
            return false;
        }
        return true;
    }

    /** Water level 0..1 of the client player, or -1 when the instrument stays hidden (no Homeostatic, link failure, no data). */
    public static double level(Player player) {
        if (failed || !loaded()) {
            return -1.0;
        }
        try {
            return HomeostaticWaterLink.level(player);
        } catch (LinkageError e) {
            failed = true;
            LOGGER.warn("[castlelib] Homeostatic water classes did not link; the water instrument stays hidden", e);
            return -1.0;
        }
    }

    /** True once a link failure has been caught. */
    public static boolean failed() {
        return failed;
    }
}
