package dev.movingcastle.castlelib.physiology.consume;

import static dev.movingcastle.castlelib.physiology.PhysiologyTuning.*;

/**
 * The closed form of §9.3 (part 2c1), pure maths on primitives; time {@code t} is game ticks since the curve's stamp.
 * {@code bac(t) = bac0 + c·g·(1 - 2^(-t/h)) - β·t}, floored at 0: Widmark ({@code c = 100 / (r × body g)} g/dL per gram),
 * first-order absorption of the gut's {@code g} grams with half-time {@code h}, zero-order elimination {@code β}. The curve
 * is concave, so it rises to one peak, then falls to one zero, after which it stays 0.
 */
public final class AlcoholMath {
    private static final double LN2 = Math.log(2.0);
    private static final int NEWTON_STEPS = 40;
    private static final double TOLERANCE_TICKS = 0.05;

    private AlcoholMath() {
    }

    /** g/dL per gram absorbed (Widmark). */
    public static double perGram() {
        return 100.0 / (ALCOHOL_WIDMARK_R * ALCOHOL_BODY_G);
    }

    /** The unfloored curve. */
    static double raw(double bac0, double gut, double half, double t) {
        return bac0 + perGram() * gut * (1.0 - Math.pow(2.0, -t / half)) - ALCOHOL_ELIM_PER_GAME_TICK * t;
    }

    private static double slope(double gut, double half, double t) {
        return perGram() * gut * LN2 / half * Math.pow(2.0, -t / half) - ALCOHOL_ELIM_PER_GAME_TICK;
    }

    /**
     * BAC at {@code t} (g/dL), 0 at or after the zero. The curve is concave and starts at {@code bac0 >= 0}, so before
     * the peak it is at least {@code bac0} and after its zero it stays negative: the floor is exact.
     */
    public static double bac(double bac0, double gut, double half, double t) {
        if (t <= 0) {
            return Math.max(0.0, bac0);
        }
        return Math.max(0.0, raw(bac0, gut, half, t));
    }

    /** Grams still in the gut at {@code t}. */
    public static double gut(double gut, double half, double t) {
        return t <= 0 ? gut : gut * Math.pow(2.0, -t / half);
    }

    /** The peak's time (0 when the curve only falls). */
    public static double peakTime(double bac0, double gut, double half) {
        double k = perGram() * gut * LN2 / (half * ALCOHOL_ELIM_PER_GAME_TICK);
        return k <= 1.0 ? 0.0 : half * Math.log(k) / LN2;
    }

    /** The peak BAC of the curve. */
    public static double peak(double bac0, double gut, double half) {
        return Math.max(0.0, raw(bac0, gut, half, peakTime(bac0, gut, half)));
    }

    /** The time the curve reaches 0 after its peak (Newton from the right: monotone on a concave curve). */
    public static double zeroTime(double bac0, double gut, double half) {
        return downTime(bac0, gut, half, 0.0);
    }

    /**
     * The first time at or after the peak the curve falls to {@code level} ({@code 0} if the peak is already under it).
     * Newton from the right of the root.
     */
    public static double downTime(double bac0, double gut, double half, double level) {
        double tp = peakTime(bac0, gut, half);
        if (raw(bac0, gut, half, tp) <= level) {
            return tp;
        }
        double t = Math.max(tp, (bac0 + perGram() * gut - level) / ALCOHOL_ELIM_PER_GAME_TICK);
        for (int i = 0; i < NEWTON_STEPS; i++) {
            double f = raw(bac0, gut, half, t) - level;
            double s = slope(gut, half, t);
            if (s >= 0) {
                break;
            }
            double next = t - f / s;
            if (Math.abs(next - t) < TOLERANCE_TICKS) {
                t = next;
                break;
            }
            t = Math.max(tp, next);
        }
        return t;
    }

    /**
     * The first time the rising curve reaches {@code level}: 0 if it starts at or over it, -1 if its peak stays under it.
     * Newton from the left of the root (monotone on a concave curve).
     */
    public static double upTime(double bac0, double gut, double half, double level) {
        if (bac0 >= level) {
            return 0.0;
        }
        double tp = peakTime(bac0, gut, half);
        if (raw(bac0, gut, half, tp) < level) {
            return -1.0;
        }
        double t = 0.0;
        for (int i = 0; i < NEWTON_STEPS; i++) {
            double f = raw(bac0, gut, half, t) - level;
            double s = slope(gut, half, t);
            if (s <= 0) {
                break;
            }
            double next = t - f / s;
            if (Math.abs(next - t) < TOLERANCE_TICKS) {
                t = next;
                break;
            }
            t = Math.min(tp, next);
        }
        return Math.min(tp, t);
    }

    /** The consumption band of a BAC: 0 none, 1 at 0.02, 2 at 0.05, 3 at 0.08, 4 at 0.15. */
    public static int band(double bac) {
        if (bac >= BAC_BAND_BALANCE) {
            return 4;
        }
        if (bac >= BAC_BAND_COORDINATION) {
            return 3;
        }
        if (bac >= BAC_BAND_JUDGMENT) {
            return 2;
        }
        return bac >= BAC_BAND_ANALGESIC ? 1 : 0;
    }

    /** The threshold of a band 1..4. */
    static double threshold(int band) {
        return switch (band) {
            case 1 -> BAC_BAND_ANALGESIC;
            case 2 -> BAC_BAND_JUDGMENT;
            case 3 -> BAC_BAND_COORDINATION;
            default -> BAC_BAND_BALANCE;
        };
    }

    /** The next time after {@code t} the curve's band changes or it reaches 0, or -1 when nothing changes. */
    public static double nextChange(double bac0, double gut, double half, double t) {
        double best = Double.MAX_VALUE;
        double tp = peakTime(bac0, gut, half);
        for (int b = 1; b <= 4; b++) {
            double level = threshold(b);
            double up = upTime(bac0, gut, half, level);
            if (up > t + TOLERANCE_TICKS && up < best) {
                best = up;
            }
            if (peak(bac0, gut, half) >= level) {
                double down = downTime(bac0, gut, half, level);
                if (down > tp && down > t + TOLERANCE_TICKS && down < best) {
                    best = down;
                }
            }
        }
        double zero = zeroTime(bac0, gut, half);
        if (zero > t + TOLERANCE_TICKS && zero < best) {
            best = zero;
        }
        return best == Double.MAX_VALUE ? -1.0 : best;
    }

    /** Homeostatic water exhaustion for {@code grams} absorbed (10 mL a gram, 0.42 L a point, 4.0 a point); 0 when dry. */
    public static double diuresisExhaustion(double grams, double water) {
        if (grams <= 0 || water < DIURESIS_DRY_WATER) {
            return 0.0;
        }
        return grams * DIURESIS_ML_PER_G / WATER_POINT_ML * WATER_EXHAUSTION_PER_POINT;
    }

    /** The hangover's length in game ticks for a peak (0 under 0.05; {@code peak / 0.15} days, at most 1). */
    public static long hangoverTicks(double peak) {
        if (peak < HANGOVER_MIN_PEAK) {
            return 0L;
        }
        return Math.round(Math.min(HANGOVER_MAX_DAYS, peak / HANGOVER_PEAK_PER_DAY) * GAME_DAY_TICKS);
    }
}
