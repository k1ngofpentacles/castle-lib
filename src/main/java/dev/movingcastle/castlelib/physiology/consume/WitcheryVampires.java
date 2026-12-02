package dev.movingcastle.castlelib.physiology.consume;

import java.lang.reflect.Method;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.world.entity.player.Player;
import net.neoforged.fml.ModList;

/**
 * Witchery's vampirism (§9.4: a vampire gets no nausea, no food and no infection from blood). The only class that names
 * Witchery: {@code dev.sterner.witchery.feature.affliction.vampire.VampirePlayerAttachment.getData(Player).isVampire()}
 * (Witchery 0.5.42, scout 2c §3), reached by reflection behind a cached {@code isLoaded("witchery")}, as
 * {@code SableSpawnBlocker} does for Sable. Witchery is tier C: we name its ids and call its public check, copy nothing.
 * A lookup that fails is one WARN and every player reads as not a vampire.
 */
public final class WitcheryVampires {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib_consumables");
    private static final String ATTACHMENT = "dev.sterner.witchery.feature.affliction.vampire.VampirePlayerAttachment";

    private static volatile boolean resolved;
    private static Method getData;
    private static Method isVampire;

    private WitcheryVampires() {
    }

    /** Whether Witchery is loaded and its check resolved. */
    public static boolean available() {
        resolve();
        return isVampire != null;
    }

    /** Whether {@code player} is a Witchery vampire (false without Witchery). */
    public static boolean isVampire(Player player) {
        resolve();
        if (isVampire == null) {
            return false;
        }
        try {
            Object data = getData.invoke(null, player);
            return data != null && (boolean) isVampire.invoke(data);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn("Witchery vampire check failed; reading players as not vampires", e);
            isVampire = null;
            return false;
        }
    }

    private static void resolve() {
        if (resolved) {
            return;
        }
        synchronized (WitcheryVampires.class) {
            if (resolved) {
                return;
            }
            if (ModList.get() != null && ModList.get().isLoaded("witchery")) {
                try {
                    Class<?> c = Class.forName(ATTACHMENT);
                    Method g = c.getMethod("getData", Player.class);
                    Method v = g.getReturnType().getMethod("isVampire");
                    getData = g;
                    isVampire = v;
                } catch (ReflectiveOperationException | RuntimeException e) {
                    LOG.warn("Witchery is loaded but its vampire check was not found; vampires drink blood as anyone", e);
                }
            }
            resolved = true;
        }
    }
}
