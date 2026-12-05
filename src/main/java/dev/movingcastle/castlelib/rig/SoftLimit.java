package dev.movingcastle.castlelib.rig;

/**
 * Canon motions M1c: the smoothed limit clamp for an added offset (design section 3, line 63: "the clamp is itself smoothed").
 * Pure and common. {@code RigPoseMath.clampAdd} delegates here.
 *
 * <p>The added part {@code delta} meets the headroom {@code h} (distance from the current value to the limit in the direction of the
 * delta). Up to {@code h - k} it passes unchanged; in the last {@code k} degrees it eases in with {@code tanh}, which has slope 1 at
 * the join (the result is continuous in value and slope) and never reaches {@code h}. The knee {@code k} is {@link #KNEE_DEG} but
 * never wider than the headroom, so with no headroom the result is 0 (the value stays where it was, as the dead stop did).
 */
public final class SoftLimit {
    /**
     * Knee width in degrees. PROVISIONAL(clamp-knee): chosen as about 5 to 13 percent of the joint ranges in joints.json (90 to 225
     * degrees), wide enough that a 30 to 40 degree carry visibly eases into the limit instead of stopping, narrow enough that
     * ordinary poses a few tens of degrees from a limit are untouched. Not measured against a look target yet.
     */
    public static final double KNEE_DEG = 12.0;

    private SoftLimit() {
    }

    /** The eased amount of a non-negative {@code delta} against the headroom {@code h} (>= 0). */
    public static double ease(double delta, double h, double knee) {
        if (h <= 0 || delta <= 0) return 0;
        double k = Math.min(knee, h), start = h - k;
        if (delta <= start) return delta;
        return start + k * Math.tanh((delta - start) / k);
    }

    /** {@code current + delta} kept inside {@code [min, max]} by easing; a {@code current} already past a limit is left as it is. */
    public static double add(double current, double delta, double min, double max, double knee) {
        if (delta > 0) return current + ease(delta, max - current, knee);
        if (delta < 0) return current - ease(-delta, current - min, knee);
        return current;
    }
}
