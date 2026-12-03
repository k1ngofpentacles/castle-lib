package dev.movingcastle.castlelib.keys.wheel;

/**
 * Pure arithmetic of the inventory index tabs (round 2 MANIFEST section 4; panel 176 wide, tabs 22x22, pitch 21).
 * All numbers are GUI px; no client classes. {@code leftPos}/{@code topPos} are the inventory panel's corner.
 */
public final class TabLayout {
    public static final int PANEL_WIDTH = 176;
    public static final int TAB = 22;
    public static final int PITCH = 21;
    public static final int RIGHT_MARGIN = 3;
    /** Icon offset from the tab's corner: x. */
    public static final int ICON_X = 3;
    /** Icon offset y at rest; hovered it is one less. */
    public static final int ICON_Y_REST = 5;
    public static final int ICON_Y_HOVER = 4;
    /** Text top of the title tooltip relative to topPos. */
    public static final int TITLE_TEXT_TOP = -36;

    private TabLayout() {
    }

    /** {@code 22 + (n - 1) * 21}; 0 for n of 0 or less. */
    public static int total(int n) {
        return n <= 0 ? 0 : TAB + (n - 1) * PITCH;
    }

    /** Left edge of the strip. */
    public static int x0(int leftPos, int n) {
        return leftPos + PANEL_WIDTH - RIGHT_MARGIN - total(n);
    }

    /** Left edge of tab {@code i}. */
    public static int tabX(int leftPos, int n, int i) {
        return x0(leftPos, n) + i * PITCH;
    }

    /** Top edge of every tab. */
    public static int tabY(int topPos) {
        return topPos - TAB;
    }

    /** Index of the tab under the mouse, or -1. The last tab is one px wider (22). */
    public static int hit(int leftPos, int topPos, int n, double mx, double my) {
        if (n <= 0 || my < topPos - TAB || my >= topPos) {
            return -1;
        }
        int x0 = x0(leftPos, n);
        if (mx < x0 || mx >= x0 + total(n)) {
            return -1;
        }
        int i = (int) Math.floor((mx - x0) / PITCH);
        return Math.min(i, n - 1);
    }

    /** {@code (hovered ? 1 : 0) + (tapTarget ? 2 : 0)}. */
    public static int state(boolean hovered, boolean tapTarget) {
        return (hovered ? 1 : 0) + (tapTarget ? 2 : 0);
    }

    /** Texture u of a state. */
    public static int u(int state) {
        return TAB * state;
    }
}
