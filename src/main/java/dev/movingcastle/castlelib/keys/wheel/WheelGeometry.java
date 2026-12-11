package dev.movingcastle.castlelib.keys.wheel;

/**
 * Screen arithmetic of the menu wheel's dial (round 3 manifest, round 2 manifest 3.4, 3.6, 3.9). Pure integers, no client
 * classes. {@code w}/{@code h} are the GUI-scaled screen size.
 */
public final class WheelGeometry {
    /** Texel width of {@code rule.png}. */
    public static final int RULE_TEXELS = 128;
    /** Distance from a bottom corner pivot to the screen's bottom (round 2 manifest 3.9). */
    public static final int CORNER_BOTTOM_UP = 22;
    /** Margin of a corner placement. */
    public static final int CORNER_MARGIN = 4;

    private WheelGeometry() {
    }

    /** Pivot x. {@code frameW} is the frame's width in texels. */
    public static int pivotX(WheelPlacement p, int w, int frameW) {
        switch (p) {
            case TOP_LEFT:
            case BOTTOM_LEFT:
                return CORNER_MARGIN + frameW / 4;
            case TOP_RIGHT:
            case BOTTOM_RIGHT:
                return w - CORNER_MARGIN - frameW / 4;
            default:
                return w / 2;
        }
    }

    /**
     * Pivot y. {@code pivotUp} is the hotbar pivot's height above the bottom (47); {@code pivotInFrameY} the frame's pivot
     * row in texels. The centre fan stands with its pivot at the screen centre plus py/4: PROVISIONAL(wheel-centre-look).
     */
    public static int pivotY(WheelPlacement p, int h, int pivotUp, int pivotInFrameY) {
        switch (p) {
            case CENTRE:
                return h / 2 + pivotInFrameY / 4;
            case TOP_LEFT:
            case TOP_RIGHT:
                return CORNER_MARGIN + pivotInFrameY / 2;
            case BOTTOM_LEFT:
            case BOTTOM_RIGHT:
                return h - CORNER_BOTTOM_UP;
            default:
                return h - pivotUp;
        }
    }

    /** The iris's outer rim radius in GUI px (iris round 2, R2.rimOut). */
    public static final double IRIS_RIM = 25.6;
    /** Where the rows' inner ends stand while the iris is open: rim + 2 px, rounded (28). */
    public static final int ROW_TARGET_INNER = (int) Math.round(IRIS_RIM + 2.0);
    /** Closed distance of the rows' inner ends from the centre with the HUD instruments (14) and with the vanilla rows (10). */
    public static final int INNER_INSTRUMENTS = 14;
    public static final int INNER_VANILLA = 10;

    /** The iris's smoothstep, {@code u^2 (3 - 2u)} clamped to 0..1 (iris2.js). */
    public static double ease(double u) {
        return u <= 0 ? 0 : u >= 1 ? 1 : u * u * (3 - 2 * u);
    }

    /**
     * Rows move only for the hotbar placement: GUI px for unfold {@code e}, so their inner ends (at {@code innerEnd} GUI px from
     * the centre when closed) clear the iris. Translate only; the rows never fade.
     */
    public static int rowPush(WheelPlacement p, int innerEnd, double e) {
        return p == WheelPlacement.HOTBAR ? (int) Math.round(Math.max(0, ROW_TARGET_INNER - innerEnd) * ease(e)) : 0;
    }

    /** Title plate width: text width + 22 (round 3). */
    public static int plateWidth(int textWidth) {
        return textWidth + 22;
    }

    /** Title plate x0: centred on the pivot, clamped to {@code [2, w - 2 - plateW]}. */
    public static int plateX0(int pivotX, int plateW, int w) {
        int x0 = Math.round(pivotX - plateW / 2f);
        return Math.max(2, Math.min(w - 2 - plateW, x0));
    }

    /** Rule texels to blit with the hub: the rightmost {@code 2 * len - 27} (tip {@code len} GUI px out); 0 when it hides in the hub. */
    public static int ruleWidthWithHub(int len) {
        return Math.max(0, Math.min(RULE_TEXELS, 2 * len - 27));
    }

    /** Where that part starts, texels (13.5 GUI px). */
    public static int ruleStartWithHub() {
        return 27;
    }

    /** Rule texels to blit without the hub (round 2 manifest 3.4): {@code 2 * (len + 2)}. */
    public static int ruleWidthNoHub(int len) {
        return Math.min(RULE_TEXELS, 2 * (len + 2));
    }

    /** Where that part starts, texels. */
    public static int ruleStartNoHub() {
        return -4;
    }
}
