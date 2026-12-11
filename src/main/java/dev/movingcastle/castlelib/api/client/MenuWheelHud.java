package dev.movingcastle.castlelib.api.client;

import dev.movingcastle.castlelib.keys.client.wheel.WheelHud;

/**
 * Read-only view of the menu wheel for our Homeostatic fork (it is not edited by Castle Lib). The fork reads these each frame
 * when it draws the thirst row and the temperature gauge, and adds them to its own positions, so the right-hand rows move
 * apart with the dial and the gauge sits in the dial's hub (round 3 of the menu wheel).
 *
 * <p>Client only; call from the render thread. Every method costs one boolean while the wheel is closed and returns 0 / false
 * then. Values are whole GUI pixels.
 */
public final class MenuWheelHud {
    private MenuWheelHud() {
    }

    /** GUI px to add to the x of the thirst row (and anything else on the right side): {@code +push * e}; 0 when closed. */
    public static float rightRowOffsetX() {
        return WheelHud.rowOffset(1);
    }

    /** GUI px to add to the gauge's y: {@code -gauge_lift * e} (up; gauge_lift is 2 in menu_wheel_layout.json) while the dial is open with a hub; 0 when closed. */
    public static float gaugeOffsetY() {
        return WheelHud.gaugeOffsetY();
    }

    /** True while the dial is drawn. */
    public static boolean isOpen() {
        return WheelHud.open();
    }
}
