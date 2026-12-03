package dev.movingcastle.castlelib.hud;

/**
 * The run-time maths of the HUD instruments: exact ports of round 8's {@code tube8} (docs/consults/castle-lib-menu-radial-tabs/
 * round8/gen/hud8.js) and the helpers it calls ({@code warnA} hud5.js, {@code breath4}, {@code shake4}, {@code h1} orb4.js,
 * {@code heart7}, {@code vn} hud7.js). Pure Java, no Minecraft imports. Every value is a function of
 * (kind, level fraction, time in seconds, surge): no random numbers (the hashes are the sketch's), no state, no allocation
 * once a {@link Frame} exists.
 */
public final class InstrumentMath {
    private static final double TAU = Math.PI * 2;

    /** Number of glass texels (126), and atlas constants of {@code hud_instruments.json}. */
    public static final int GLASS_TEXELS = 126;
    public static final int L_COUNT = 33;
    public static final double L_STEP = 0.05;
    public static final int A_STEPS = 5;
    /** One row of the vanilla stack: what an instrument adds to leftHeight / rightHeight. */
    public static final int ROW_STEP = 10;
    /** The default thresholds (round 5): warning from 45 %, worst at 10 %. The client options override. */
    public static final double WARN_FROM = 0.45;
    public static final double WORST_AT = 0.10;

    /** The five instruments. Colours and periods come from the {@link Style} ({@code hud_instruments.json}). */
    public enum Kind {
        HEALTH("health", false),
        HUNGER("hunger", true),
        THIRST("water", true),
        AIR("air", true),
        ARMOR("armor", false);

        /** The texture name stem ({@code fill_<file>.png}). */
        public final String file;
        /** Right-side kinds fill from the right and stand in the right column. */
        public final boolean right;

        Kind(String file, boolean right) {
            this.file = file;
            this.right = right;
        }
    }

    private InstrumentMath() {
    }

    public static double clamp01(double x) {
        return Math.max(0, Math.min(1, x));
    }

    private static double lerp(double a, double b, double f) {
        return a + (b - a) * f;
    }

    /** {@code h1}: the sketch's hash, in [0, 1). */
    public static double h1(double i, double j) {
        double s = Math.sin(i * 127.1 + j * 311.7) * 43758.5453;
        return s - Math.floor(s);
    }

    /** {@code vn}: value noise along x with seed s. */
    public static double vn(double x, double s) {
        double i = Math.floor(x), f = x - i, u = f * f * (3 - 2 * f);
        return h1(i, s) * (1 - u) + h1(i + 1, s) * u;
    }

    /** {@code warnA}: 0 at {@code from} and above, 1 at {@code full} and below. */
    public static double warnA(double frac, double from, double full) {
        if (from <= full) {
            return frac < from ? 1 : 0;
        }
        return clamp01((from - frac) / (from - full));
    }

    public static double warnA(double frac) {
        return warnA(frac, WARN_FROM, WORST_AT);
    }

    /** {@code shake4}: the tremor band, 7 to 9 Hz (a is unused, as in the sketch). */
    public static double shake4(Style s, double t) {
        return s.mixA * Math.sin(TAU * s.hzA * t) + s.mixB * Math.sin(TAU * s.hzB * t + s.phaseB);
    }

    /** {@code heart7} with {@code B = true}: the throb, which misses beats under a quarter. */
    public static double heart7(Style s, double a, double t) {
        double rate = (s.bpmCalm + (s.bpmWorst - s.bpmCalm) * a) / 60, n = Math.floor(t * rate), ph = t * rate - n;
        if (a > s.missAbove && h1(n, 5) < s.missChance) {
            return 0;
        }
        return Math.max(Math.exp(-Math.pow((ph - s.peak1At) / s.peak1Width, 2)),
                s.peak2Gain * Math.exp(-Math.pow((ph - s.peak2At) / s.peak2Width, 2)));
    }

    // breath4's capital table, columns a = 0, .25, .5, .75, 1
    private static final double[] BT_K = {8, 6.6, 5.25, 3.9, 2.5};
    private static final double[] BT_FLOOR = {0, 0, 0, 0.08, 0.3};
    private static final double[] BT_JD = {0, 0.03, 0.1, 0.25, 0.4};

    private static double tab(double[] v, double a) {
        double p = Math.min(3.999, Math.max(0, a * 4));
        int i = (int) Math.floor(p);
        return v[i] + (v[i + 1] - v[i]) * (p - i);
    }

    private static double smooth(double v) {
        return v * v * (3 - 2 * v);
    }

    /** {@code breath4}: writes {@code lvl} to out[0] and {@code E} to out[1]. */
    public static void breath4(Style style, double a, double t, double[] out) {
        double cycle = style.breathCycle * Math.pow(style.breathRatio, a);
        double n = Math.floor(t / cycle), p = t / cycle - n;
        double hf = 0.25 * Math.pow(1 - a, 2.5), he = 0.25 * Math.pow(1 - a, 1.5);
        double r = 1 - 1.35 * a + 1.5 * a * a, rest = 1 - hf - he, tin = rest * r / (1 + r), tout = rest - tin;
        double lvl;
        if (p < tin) {
            lvl = smooth(p / tin);
        } else if (p < tin + hf) {
            lvl = 1;
        } else if (p < tin + hf + tout) {
            lvl = 1 - smooth((p - tin - hf) / tout);
        } else {
            lvl = 0;
        }
        double depth = 1 + tab(BT_JD, a) * (h1(n, 17) * 2 - 1), k = tab(BT_K, a), fl = tab(BT_FLOOR, a);
        boolean hold = p >= tin && p < tin + hf;
        double u = (p >= tin + hf ? p - tin - hf : p + 1 - tin - hf) / (1 - hf);
        double build = hold ? fl : fl + (1 - fl) * (Math.exp(k * u) - 1) / (Math.exp(k) - 1);
        double since = ((p - tin + 1) % 1) * cycle, s = since / Math.max(hf * cycle, 0.5);
        double decay = s < 1 ? fl + (1 - fl) * (1 - s) * (1 - s) : fl;
        out[0] = lvl * depth;
        out[1] = Math.min(1, Math.max(build, decay) * depth);
    }

    /** Surge (0..1: it is being refilled now) from the time the level last rose. */
    public static double surge(double now, double lastRise, double seconds) {
        if (!(lastRise <= now)) {
            return 0;
        }
        return clamp01(1 - (now - lastRise) / seconds);
    }

    /** Per instrument: the last level and when it last rose. Two doubles, no allocation per frame. */
    public static final class SurgeTracker {
        private double last = Double.NaN;
        private double lastRise = Double.NEGATIVE_INFINITY;
        private double lastNow = Double.NaN;

        /**
         * Feed this frame's level; returns the surge. A clock that went back (new world) forgets the rise; a gap longer
         * than {@code staleSeconds} since the previous update (the row was hidden) is a fresh start: no comparison against
         * the stale level, no surge.
         */
        public double update(double level, double now, double seconds, double staleSeconds) {
            if (lastRise > now) {
                lastRise = Double.NEGATIVE_INFINITY;
            }
            if (!Double.isNaN(lastNow) && now - lastNow > staleSeconds) {
                last = Double.NaN;
                lastRise = Double.NEGATIVE_INFINITY;
            }
            lastNow = now;
            if (!Double.isNaN(last) && level > last + 1.0e-6) {
                lastRise = now;
            }
            last = level;
            return surge(now, lastRise, seconds);
        }
    }

    /**
     * One instrument's numbers for one frame: {@code tube8}'s L, the fill length, the lamp, the halo and the atlas strips.
     * Reuse one per instrument; {@link #compute} allocates nothing.
     */
    public static final class Frame {
        private final double[] breath = new double[2];
        /** Warning amount a (0 for armour). */
        public double a;
        /** The light beneath, before the atlas clamp. */
        public double light;
        /** Fill length in texels (0..126), shake offset included. */
        public double fc;
        /** The shake offset in texels (water and air only), already rounded. */
        public int shake;
        /** Breath level and its E, as in the sketch ({@code {lvl:1,E:0}} when a = 0). */
        public double breathLvl, breathE;
        /** Lamp brightness 0..1 and colour (lerp of orange to red by a). */
        public double lampB, lampR, lampG, lampB2;
        /** The inner-cap lamp's two texel colours, packed 0xRRGGBB: base (3 of 4 texels) and the lit corner. */
        public int lampBase, lampCorner;
        /** Halo alpha along the tube (0 when a = 0), and the lamp halo's alpha (0.45 lampB). */
        public double tubeHalo, lampHalo;
        /** The two atlas strips to cross-fade (strip = aIndex * 33 + lIndex) and the weight of the second (0..1). */
        public int stripLo, stripHi;
        public double stripWeight;
        /** Atlas a index (0..4) the strips use. */
        public int aIndex;

        /** Texels of the fill that are drawn: ceil(fc). */
        public int covered() {
            return (int) Math.ceil(fc);
        }

        /** The column (distance from the filling end) of the air needle, {@code min(125, floor(fc))}. */
        public int needleColumn() {
            return Math.min(GLASS_TEXELS - 1, (int) Math.floor(fc));
        }

        /**
         * @param frac    level, 0..1
         * @param t       seconds (game time plus partial tick)
         * @param surge   0..1 from {@link SurgeTracker}
         * @param warnFrom the "warn at" fraction (0.45); {@code worstAt} the "worst at" fraction (0.10)
         */
        public void compute(Style s, Kind kind, double frac, double t, double surge, double warnFrom, double worstAt) {
            frac = clamp01(frac);
            boolean armor = kind == Kind.ARMOR;
            a = armor ? 0 : warnA(frac, warnFrom, worstAt);
            if (a > 0) {
                breath4(s, a * s.breathWarnScale, t, breath);
                breathLvl = breath[0];
                breathE = breath[1];
            } else {
                breathLvl = 1;
                breathE = 0;
            }
            double l = s.lightBase - s.lightWarnDrop * a;
            if (armor) {
                l = s.lightBase;
            } else if (kind == Kind.HEALTH) {
                l += (s.throbBase + s.throbWarn * a) * heart7(s, a, t);
            } else if (a > 0) {
                l *= 1 - s.breathDim * a * (1 - breathLvl);
            } else {
                l += s.swell * Math.sin(6.2832 * t / s.kinds[kind.ordinal()].period);
            }
            if (kind == Kind.HUNGER && a > 0) {
                l *= 1 - s.flicker * a * Math.max(0, vn(t * s.flickerRate, 7) - s.flickerFloor) / s.flickerSpan;
            }
            l += s.surgeGlow * surge;
            light = l;
            shake = 0;
            if (a > 0 && (kind == Kind.AIR ? a >= s.airFrom : kind == Kind.THIRST && a >= s.thirstFrom)) {
                shake = (int) Math.round(shake4(s, t) * Math.max(breathE, s.minDepth) * (kind == Kind.AIR ? s.airAmp : s.thirstAmp));
            }
            fc = Math.max(0, Math.min(GLASS_TEXELS, frac * GLASS_TEXELS + shake));
            lampB = a > 0 ? (s.lampBase + s.lampGain * a) * (s.lampBreathFloor + s.lampBreathGain * breathLvl) : 0;
            lampR = lerp(s.lampA[0], s.lampB[0], a);
            lampG = lerp(s.lampA[1], s.lampB[1], a);
            lampB2 = lerp(s.lampA[2], s.lampB[2], a);
            int bR = (int) Math.round(lerp(s.lampUnlit[0], lampR, lampB)), bG = (int) Math.round(lerp(s.lampUnlit[1], lampG, lampB)),
                    bB = (int) Math.round(lerp(s.lampUnlit[2], lampB2, lampB));
            lampBase = (bR << 16) | (bG << 8) | bB;
            double wh = s.sparkGain * lampB + s.sparkFloor;
            lampCorner = ((int) Math.round(lerp(bR, s.lampSpark[0], wh)) << 16) | ((int) Math.round(lerp(bG, s.lampSpark[1], wh)) << 8)
                    | (int) Math.round(lerp(bB, s.lampSpark[2], wh));
            tubeHalo = a > 0 ? (s.tubeBase + s.tubeGain * a) * (s.tubeBreathFloor + s.tubeBreathGain * breathLvl) : 0;
            lampHalo = lampB > s.lampHaloMin ? s.lampHalo * lampB : 0;
            // atlas: L in 0.05 steps up to 1.6; a snapped to the nearest of the five columns (PROVISIONAL(hud-p2-2))
            if (armor) {
                aIndex = 0;
                stripLo = 0;
                stripHi = 0;
                stripWeight = 0;
            } else {
                aIndex = (int) Math.round(a * (A_STEPS - 1));
                double x = Math.max(0, Math.min((L_COUNT - 1), l / L_STEP));
                int lo = (int) Math.floor(x);
                double w = x - lo;
                if (lo >= L_COUNT - 1) {
                    lo = L_COUNT - 1;
                    w = 0;
                }
                stripLo = aIndex * L_COUNT + lo;
                stripHi = w > 0 ? stripLo + 1 : stripLo;
                stripWeight = w;
            }
        }
    }
}
