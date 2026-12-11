package dev.movingcastle.castlelib.keys.client.wheel;

import dev.movingcastle.castlelib.hud.HudConfig;
import dev.movingcastle.castlelib.keys.wheel.WheelGeometry;
import net.neoforged.fml.ModList;

/**
 * What the open iris does to the rest of the HUD: how far the rows slide. Every method returns at once (one boolean) while the
 * wheel is idle. Client thread only; read by the layer wrappers, the hide handler and {@code api.client.MenuWheelHud}.
 */
public final class WheelHud {
    /** The mod id of the Homeostatic fork. */
    public static final String HOMEOSTATIC = "homeostatic";
    private static int homeostatic = -1;

    private WheelHud() {
    }

    /** True when Homeostatic is loaded (asked once). */
    public static boolean homeostaticLoaded() {
        if (homeostatic < 0) {
            homeostatic = ModList.get().isLoaded(HOMEOSTATIC) ? 1 : 0;
        }
        return homeostatic == 1;
    }

    /** True while the iris is drawn (not idle, not the pre-threshold hold). */
    public static boolean open() {
        return !MenuWheel.isIdle() && MenuWheel.state().visible();
    }

    /** True while the iris is drawn at the hotbar (so it draws the device and the orb itself, and the HUD's closed orb stays out). */
    public static boolean irisDrawsOrb() {
        if (!open()) {
            return false;
        }
        MenuWheel.State s = MenuWheel.state();
        return s.placement() == dev.movingcastle.castlelib.keys.wheel.WheelPlacement.HOTBAR && s.count() >= 1
            && s.menus().size() == s.count();
    }

    /**
     * Rounded GUI px the left rows move left ({@code side = -1}) or the right rows move right ({@code side = 1}) so their inner
     * ends clear the iris; 0 when closed or not the hotbar placement. Translate only: the rows are not faded or darkened.
     */
    public static int rowOffset(int side) {
        if (MenuWheel.isIdle()) {
            return 0;
        }
        MenuWheel.State s = MenuWheel.state();
        if (!s.visible()) {
            return 0;
        }
        int inner = HudConfig.instruments() ? WheelGeometry.INNER_INSTRUMENTS : WheelGeometry.INNER_VANILLA;
        return side * WheelGeometry.rowPush(s.placement(), inner, s.e());
    }

    /** Gauge rise: always 0 since the iris replaced the dial's hub (the gauge no longer sinks into it). */
    public static int gaugeOffsetY() {
        return 0;
    }
}
