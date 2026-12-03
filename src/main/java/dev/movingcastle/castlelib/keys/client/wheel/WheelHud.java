package dev.movingcastle.castlelib.keys.client.wheel;

import dev.movingcastle.castlelib.keys.wheel.WheelGeometry;
import dev.movingcastle.castlelib.keys.wheel.WheelLayoutData;
import dev.movingcastle.castlelib.keys.wheel.WheelPlacement;
import net.neoforged.fml.ModList;

/**
 * What the open dial does to the rest of the HUD: how far the rows move, whether the gauge ring is used. Every method returns
 * at once (one boolean) while the wheel is idle. Client thread only; read by the layer wrappers, the hide handler and
 * {@code api.client.MenuWheelHud}.
 */
public final class WheelHud {
    /** The mod id of the Homeostatic fork whose gauge sits in the hub. */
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

    /** True while the dial is drawn (not idle, not the pre-threshold hold). */
    public static boolean open() {
        return !MenuWheel.isIdle() && MenuWheel.state().visible();
    }

    /** The hub (gauge ring) replaces the pivot only with Homeostatic, and only where the gauge stands (hotbar placement). */
    public static boolean hubMode(WheelPlacement placement) {
        return placement == WheelPlacement.HOTBAR && homeostaticLoaded();
    }

    /** Rounded GUI px the left rows move left ({@code side = -1}) or the right rows move right ({@code side = 1}); 0 when closed or not the hotbar placement. */
    public static int rowOffset(int side) {
        if (MenuWheel.isIdle()) {
            return 0;
        }
        MenuWheel.State s = MenuWheel.state();
        if (!s.visible()) {
            return 0;
        }
        WheelLayoutData d = WheelLayout.data();
        WheelLayoutData.Count c = d == null ? null : d.count(s.count());
        return c == null ? 0 : side * WheelGeometry.rowPush(s.placement(), c.push, s.e());
    }

    /** Gauge rise in GUI px (negative = up): {@code -gaugeLift * e}, rounded; 0 when closed or no hub. */
    public static int gaugeOffsetY() {
        if (MenuWheel.isIdle()) {
            return 0;
        }
        MenuWheel.State s = MenuWheel.state();
        WheelLayoutData d = WheelLayout.data();
        if (d == null || !s.visible() || !hubMode(s.placement())) {
            return 0;
        }
        return -(int) Math.round(d.gaugeLift * s.e());
    }
}
