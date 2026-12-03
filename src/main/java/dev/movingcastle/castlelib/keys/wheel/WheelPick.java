package dev.movingcastle.castlelib.keys.wheel;

/**
 * Picking by mouse movement direction (consult round 2 MANIFEST 3.3 and 3.4, round 3 MANIFEST rule lengths). Pure: no
 * client classes, so it is unit-tested headless.
 *
 * <p>Input is the mouse movement since the menu key went down, {@code (dx, dy)} in screen px with y down. The vector is
 * clamped to {@code clampPx}; shorter than {@code deadZonePx} picks nothing; otherwise {@code dir = atan2(dx, -dy)} in
 * degrees (0 = straight up, clockwise positive) is clamped to [-90, 90] (end stops: anything below the horizon holds the
 * end slot on that side) and {@code slot = min(n - 1, floor((dir + 90) * n / 180))}. Straight down keeps the previous
 * pick. A change to a neighbouring slot needs {@code dir} past the shared edge by {@code hysteresisDeg}.
 */
public final class WheelPick {
    /** Most menus the dial draws (round 3: fans for 1 to 8). */
    public static final int MAX_MENUS = 8;

    /** Rule length when picked, GUI px, by menu count 1..8 (round 3 MANIFEST table, column "Rule length picked" = Ri + 1.5). */
    private static final int[] RULE_LEN = {22, 22, 22, 22, 27, 30, 34, 40};

    private WheelPick() {
    }

    /**
     * Outcome of one pick.
     *
     * @param slot    picked slot 0..n-1, or -1 for nothing picked
     * @param dirDeg  direction for the rule, degrees in [-90, 90]; 0 when the vector is zero
     * @param length  the clamped vector length in screen px
     * @param ruleLen rule length in GUI px: the picked length, or {@code (len + 1) / 2} (integer) while nothing is picked
     */
    public record Result(int slot, double dirDeg, double length, int ruleLen) {
    }

    /** The picked rule length for {@code n} menus (clamped to 1..8). */
    public static int pickedRuleLen(int n) {
        return RULE_LEN[Math.min(MAX_MENUS, Math.max(1, n)) - 1];
    }

    /** The rule length while nothing is picked: {@code (len + 1) / 2} in integer arithmetic. */
    public static int deadRuleLen(int n) {
        return (pickedRuleLen(n) + 1) / 2;
    }

    /** Left edge of slot {@code i} of {@code n}, degrees: {@code -90 + i * 180 / n}. */
    public static double edge(int i, int n) {
        return -90.0 + i * 180.0 / n;
    }

    /**
     * Picks a slot.
     *
     * @param prevSlot the previous pick (-1 for none), used for hysteresis and for "straight down keeps"
     * @param prevDir  the previous direction, kept for the straight-down case
     */
    public static Result pick(double dx, double dy, int n, int prevSlot, double prevDir,
                              double deadZonePx, double clampPx, double hysteresisDeg) {
        if (n <= 0) {
            return new Result(-1, 0.0, 0.0, 0);
        }
        double len = Math.hypot(dx, dy);
        if (len > clampPx && len > 0.0) {
            double k = clampPx / len;
            dx *= k;
            dy *= k;
            len = clampPx;
        }
        boolean validPrev = prevSlot >= 0 && prevSlot < n;
        if (len < deadZonePx) {
            double d = len > 0.0 ? clampDir(dx, dy) : 0.0;
            return new Result(-1, d, len, deadRuleLen(n));
        }
        if (Math.abs(dx) < 1.0e-9 && dy > 0.0) {
            // straight down keeps the pick it had (and its direction)
            return new Result(validPrev ? prevSlot : -1, validPrev ? prevDir : 0.0, len,
                    validPrev ? pickedRuleLen(n) : deadRuleLen(n));
        }
        double dir = clampDir(dx, dy);
        int slot = Math.min(n - 1, (int) Math.floor((dir + 90.0) * n / 180.0));
        if (validPrev && slot != prevSlot) {
            double lo = edge(prevSlot, n) - hysteresisDeg;
            double hi = edge(prevSlot + 1, n) + hysteresisDeg;
            if (dir >= lo && dir <= hi) {
                slot = prevSlot;
            }
        }
        return new Result(slot, dir, len, pickedRuleLen(n));
    }

    /** {@code atan2(dx, -dy)} in degrees clamped to [-90, 90]. */
    static double clampDir(double dx, double dy) {
        double dir = Math.toDegrees(Math.atan2(dx, -dy));
        return Math.max(-90.0, Math.min(90.0, dir));
    }
}
