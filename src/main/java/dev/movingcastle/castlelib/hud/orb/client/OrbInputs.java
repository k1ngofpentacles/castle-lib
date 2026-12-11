package dev.movingcastle.castlelib.hud.orb.client;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.api.client.TemperatureOrbApi;
import dev.movingcastle.castlelib.compat.homeostatic.HomeostaticOrbClient;
import dev.movingcastle.castlelib.hud.HudConfig;
import dev.movingcastle.castlelib.hud.orb.OrbDebug;
import dev.movingcastle.castlelib.hud.orb.OrbMath;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * What the orb draws now, per frame: the air temperature t (-8..8), the cold and hot warnings (0..1) and the violet way. Real
 * values come from Homeostatic through {@link HomeostaticOrbClient}; the harness may force states with system properties
 * ({@link OrbDebug}). Fields are overwritten by {@link #read()}; client thread only.
 */
final class OrbInputs {
    private static final Logger LOGGER = LoggerFactory.getLogger(CastleLib.MODID);
    private static final List<OrbDebug.State> DEBUG = OrbDebug.parse(System.getProperty(OrbDebug.PROP));
    private static final int STEP = OrbDebug.step(System.getProperty(OrbDebug.PROP_STEP));
    private static final boolean DEBUG_VIOLET = Boolean.getBoolean(OrbDebug.PROP_VIOLET);
    private static final double[] TEMPS = new double[2];
    private static int startTick = -1;
    private static int lastIndex = -1;
    /** Harness only: a state index forced by {@code /castlelib orb <n>} (wins over the time steps); -1 = none. */
    private static int forced = -1;

    /** Forces debug state {@code i} ({@code /castlelib orb <n>}); -1 goes back to the time steps. False when no states are set. */
    static boolean force(int i) {
        if (DEBUG.isEmpty() || i >= DEBUG.size()) {
            return false;
        }
        forced = i;
        return true;
    }

    double air;
    double cold;
    double hot;
    boolean violet;

    /** Fills this from the game or the debug override; false when there is nothing to draw. */
    boolean read() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return false;
        }
        if (!DEBUG.isEmpty()) {
            int tick = mc.gui.getGuiTicks();
            if (startTick < 0) {
                startTick = tick;
            }
            int i = forced >= 0 ? forced : OrbDebug.index(DEBUG.size(), STEP, Math.max(0, tick - startTick));
            OrbDebug.State s = DEBUG.get(i);
            if (i != lastIndex) {
                lastIndex = i;
                LOGGER.info("[castlelib] orb debug state {}: air={} body={} F violet={}", i, s.air(), s.bodyF(), s.violet());
            }
            air = s.air();
            cold = OrbMath.coldA(s.bodyF(), HudConfig.orbWarnColdF());
            hot = OrbMath.hotA(s.bodyF(), HudConfig.orbWarnHotF());
            violet = s.violet() >= 0 ? s.violet() == 1 : DEBUG_VIOLET || TemperatureOrbApi.secondTenancy();
            return true;
        }
        if (!HomeostaticOrbClient.read(mc.player, TEMPS)) {
            return false;
        }
        double f = OrbMath.bodyF(TEMPS[0]);
        air = OrbMath.airFromLocal(TEMPS[1]);
        cold = OrbMath.coldA(f, HudConfig.orbWarnColdF());
        hot = OrbMath.hotA(f, HudConfig.orbWarnHotF());
        violet = DEBUG_VIOLET || TemperatureOrbApi.secondTenancy();
        return true;
    }
}
