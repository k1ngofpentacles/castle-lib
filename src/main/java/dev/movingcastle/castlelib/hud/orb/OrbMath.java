package dev.movingcastle.castlelib.hud.orb;

/**
 * The temperature orb's pure maths, no Minecraft classes. Java ports of the drawing sketch's own functions (round 4 orb4.js:
 * h1, tab with the capital's table, cycle4, breath4, shake4, airColour; round 3b orb.js: mix) and the two ruled maps from
 * Homeostatic's numbers to the orb's inputs (the air to -8..8, the body to a warning 0..1). Checked in the pack tests against
 * values printed by node from the sketch (tools/orb/expected.js).
 */
public final class OrbMath {
    private static final double TAU = Math.PI * 2.0;

    /** Homeostatic {@code TemperatureRange.PARITY}, the comfortable local temperature (MC units). */
    public static final double PARITY = 1.108;
    /** {@code TemperatureRange.EXTREME_HEAT}. */
    public static final double EXTREME_HEAT = 2.557;
    /** {@code TemperatureRange.EXTREME_COLD}. */
    public static final double EXTREME_COLD = -0.3403614458;
    /** {@code TemperatureThreshold.LOW} (core, MC units): the body is harmed by cold under it. */
    public static final double HARM_COLD_CORE = 1.554216868;
    /** {@code TemperatureThreshold.WARNING_HIGH}: the body is harmed by heat over it. */
    public static final double HARM_HOT_CORE = 1.765963856;
    /** Default warning start, cold side, degrees F (ruled 2026-12-03). */
    public static final double WARN_COLD_F = 96.6;
    /** Default warning start, hot side, degrees F. */
    public static final double WARN_HOT_F = 101.5;

    private static final double[] BT_K = {8, 6.6, 5.25, 3.9, 2.5};
    private static final double[] BT_FLOOR = {0, 0, 0, .08, .3};
    private static final double[] BT_JD = {0, .03, .1, .25, .4};

    private OrbMath() {
    }

    /** The air colour as 0..255 channels and a glow 0..1. */
    public record Air(int r, int g, int b, double glow) {
    }

    /** One breath: the level 0..1 (times the jitter depth) and the tremble envelope E 0..1. */
    public record Breath(double lvl, double e) {
    }

    public static double h1(double i, double j) {
        double s = Math.sin(i * 127.1 + j * 311.7) * 43758.5453;
        return s - Math.floor(s);
    }

    /** The capital's table read at a (columns a = 0, .25, .5, .75, 1). */
    public static double tab(double[] v, double a) {
        double p = Math.min(3.999, Math.max(0, a * 4));
        int i = (int) Math.floor(p);
        return v[i] + (v[i + 1] - v[i]) * (p - i);
    }

    /** Seconds per breath: 8 s calm, about 5 s at a = .25, 1.2 s at a = 1. */
    public static double cycle4(double a) {
        return 8.0 * Math.pow(.15, a);
    }

    /**
     * The breath at an integrated phase (breaths since start; the sketch took seconds and divided by the cycle, here the
     * caller adds {@code dt / cycle4(a)} each frame so the rhythm changes smoothly as a moves).
     */
    public static Breath breath(double a, double phase) {
        double cyc = cycle4(a);
        double n = Math.floor(phase);
        double p = phase - n;
        double hf = .25 * Math.pow(1 - a, 2.5);
        double he = .25 * Math.pow(1 - a, 1.5);
        double r = 1 - 1.35 * a + 1.5 * a * a;
        double rest = 1 - hf - he;
        double tin = rest * r / (1 + r);
        double tout = rest - tin;
        double lvl;
        if (p < tin) {
            lvl = ss(p / tin);
        } else if (p < tin + hf) {
            lvl = 1;
        } else if (p < tin + hf + tout) {
            lvl = 1 - ss((p - tin - hf) / tout);
        } else {
            lvl = 0;
        }
        double depth = 1 + tab(BT_JD, a) * (h1(n, 17) * 2 - 1);
        double k = tab(BT_K, a);
        double fl = tab(BT_FLOOR, a);
        boolean hold = p >= tin && p < tin + hf;
        double u = (p >= tin + hf ? p - tin - hf : p + 1 - tin - hf) / (1 - hf);
        double build = hold ? fl : fl + (1 - fl) * (Math.exp(k * u) - 1) / (Math.exp(k) - 1);
        double since = (((p - tin + 1) % 1) * cyc);
        double s = since / Math.max(hf * cyc, .5);
        double decay = s < 1 ? fl + (1 - fl) * (1 - s) * (1 - s) : fl;
        return new Breath(lvl * depth, Math.min(1, Math.max(build, decay) * depth));
    }

    private static double ss(double v) {
        return v * v * (3 - 2 * v);
    }

    /** The tremor band, 7 to 9 Hz, t in seconds (a is unused, as in the sketch). */
    public static double shake4(double a, double t) {
        return .6 * Math.sin(TAU * 8.3 * t) + .4 * Math.sin(TAU * 7.1 * t + 1.3);
    }

    /** JS {@code mix}: each channel rounded. */
    public static int[] mix(int[] a, int[] b, double f) {
        return new int[] {(int) Math.round(a[0] + (b[0] - a[0]) * f), (int) Math.round(a[1] + (b[1] - a[1]) * f),
            (int) Math.round(a[2] + (b[2] - a[2]) * f)};
    }

    private static final int[] QUIET = {0x5d, 0x58, 0x68};
    private static final int[] VIOLET = {0x6a, 0x3f, 0xb4};
    private static final int[] COLD_END = {0x2f, 0x7f, 0xe8};
    private static final int[] HEAT_END = {0xe8, 0x36, 0x2a};

    /** The orb's colour and glow for the air temperature t (-8..8): the quiet way, or the violet way (second tenancy). */
    public static Air airColour(double t, boolean violet) {
        double f = Math.min(1, Math.abs(t) / 8);
        int[] end = t < 0 ? COLD_END : HEAT_END;
        if (violet) {
            int[] c = mix(VIOLET, end, Math.pow(f, .9));
            return new Air(c[0], c[1], c[2], .3 + .6 * Math.pow(f, 1.2));
        }
        int[] c = mix(QUIET, end, Math.pow(f, .8));
        return new Air(c[0], c[1], c[2], Math.pow(f, 1.3));
    }

    private static double clamp01(double v) {
        return Math.min(1, Math.max(0, v));
    }

    /**
     * Air t in -8..8 from Homeostatic's local temperature (MC units). PROVISIONAL(orb-air-cold-scale): Homeostatic's own
     * blob divides the cold side by 4.0 (TempHelper.java:157), so its cold row stays at 0 until 10 F; ours is symmetric with
     * the hot side.
     */
    public static double airFromLocal(double local) {
        if (local >= PARITY) {
            return 8 * clamp01((local - PARITY) / (EXTREME_HEAT - PARITY));
        }
        return -8 * clamp01((PARITY - local) / (PARITY - EXTREME_COLD));
    }

    /** {@code TempHelper.convertMcTemp(core, true)}. */
    public static double bodyF(double core) {
        return 25.27027027 + 44.86486486 * core;
    }

    /** Cold warning 0..1: 0 at the warning start, 1 at the point of harm (95.0 F). */
    public static double coldA(double f, double warnColdF) {
        double harm = bodyF(HARM_COLD_CORE);
        return clamp01((warnColdF - f) / (warnColdF - harm));
    }

    /** Hot warning 0..1: 0 at the warning start, 1 at the point of harm (104.5 F). */
    public static double hotA(double f, double warnHotF) {
        double harm = bodyF(HARM_HOT_CORE);
        return clamp01((f - warnHotF) / (harm - warnHotF));
    }
}
