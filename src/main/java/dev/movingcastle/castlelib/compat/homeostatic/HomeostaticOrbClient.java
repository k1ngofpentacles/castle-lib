package dev.movingcastle.castlelib.compat.homeostatic;

import net.minecraft.world.entity.player.Player;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client-safe gate for the temperature orb. Without Homeostatic nothing beyond one boolean test runs and no Homeostatic class
 * is touched. With it, {@link HomeostaticOrbLink} reads the client player's core and local temperature; a
 * {@link LinkageError} is caught once, logged once, and the orb then stays off (Homeostatic's blob stays).
 */
public final class HomeostaticOrbClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static Boolean loaded;
    private static boolean failed;

    private HomeostaticOrbClient() {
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

    /** True when Homeostatic is loaded and has not failed to link. Cheap. */
    public static boolean available() {
        return !failed && loaded();
    }

    /** True when Homeostatic would draw its own HUD now (config loaded; not creative, spectator or a vampire). */
    public static boolean shouldDraw() {
        if (!available()) {
            return false;
        }
        try {
            return HomeostaticOrbLink.shouldDraw();
        } catch (LinkageError e) {
            fail(e);
            return false;
        }
    }

    /** Core and local temperature (MC units) into {@code out[0..1]}; false when unavailable. */
    public static boolean read(Player player, double[] out) {
        if (!available()) {
            return false;
        }
        try {
            return HomeostaticOrbLink.read(player, out);
        } catch (LinkageError e) {
            fail(e);
            return false;
        }
    }

    private static void fail(LinkageError e) {
        failed = true;
        LOGGER.warn("[castlelib] Homeostatic temperature classes did not link; the temperature orb stays off", e);
    }
}
