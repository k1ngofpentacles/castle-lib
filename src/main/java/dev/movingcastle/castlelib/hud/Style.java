package dev.movingcastle.castlelib.hud;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Every look number of the HUD instruments, as an immutable snapshot read from {@code hud_instruments.json} (written by
 * {@code tools/gen_hud_instruments.py} from its {@code STYLE} block). Pure: no Minecraft imports, so {@link InstrumentMath}
 * and the tests use it directly. {@link #parse} falls back, key by key, to the built-in default (today's value) and reports
 * each fallback in {@code warnings}; {@link #defaults()} is the parse of an empty object.
 */
public final class Style {
    /** Per kind: halo colour (0xRRGGBB), lit colour, swell period in seconds (0 for health and armour). */
    public static final class KindStyle {
        public final int halo, litR, litG, litB, period;

        KindStyle(int halo, int[] lit, int period) {
            this.halo = halo;
            this.litR = lit[0];
            this.litG = lit[1];
            this.litB = lit[2];
            this.period = period;
        }
    }

    private static final String[] KIND_KEYS = {"health", "hunger", "thirst", "air", "armor"};
    private static final int[] DEF_HALO = {0xe23c26, 0xe0a634, 0x74c0da, 0xd6e6ea, 0xa8aeb8};
    private static final int[][] DEF_LIT = {{226, 60, 38}, {224, 166, 52}, {116, 192, 218}, {214, 230, 234}, {168, 174, 184}};
    private static final int[] DEF_PERIOD = {0, 11, 13, 9, 0};

    public final KindStyle[] kinds = new KindStyle[5];
    /** Lamp colours: a (calm) and b (worst), unlit, the spark of the lit corner. */
    public final int[] lampA, lampB, lampUnlit, lampSpark;
    /** The air needle, its shade on the next texel, and the shade's alpha. */
    public final int[] needle, needleShade;
    public final double needleShadeNext;
    /** The edge highlight: last texels lightened towards the lit colour by this. */
    public final double edgeLighten;
    public final int edgeTexels, airFadeTexels;
    public final double surgeSeconds, surgeGlow, surgeStaleSeconds;
    // light
    public final double lightBase, lightWarnDrop, throbBase, throbWarn, breathDim, swell, flicker, flickerRate, flickerFloor, flickerSpan;
    // throb (heart)
    public final double bpmCalm, bpmWorst, missAbove, missChance, peak1At, peak1Width, peak2At, peak2Width, peak2Gain;
    // breath
    public final double breathCycle, breathRatio, breathWarnScale;
    // strain (the tremor)
    public final double airFrom, airAmp, thirstFrom, thirstAmp, minDepth, hzA, hzB, mixA, mixB, phaseB;
    // lamp glow
    public final double lampBase, lampGain, lampBreathFloor, lampBreathGain, sparkGain, sparkFloor, lampHalo, lampHaloMin;
    public final int lampHaloRadius;
    // tube halo
    public final double tubeBase, tubeGain, tubeBreathFloor, tubeBreathGain;
    public final int tubeHaloCount, tubeHaloRadius;
    /** Texture templates ({@code {file}} stands for the kind's file stem), namespace included. */
    public final String texFrame, texFill, texOver, texLabel, texHalo;
    /** One entry per key that was missing or wrong and fell back to its default. */
    public final List<String> warnings;

    private static final Style DEFAULTS = parse(new JsonObject());

    public static Style defaults() {
        return DEFAULTS;
    }

    /** A parse that reports each fallback in {@link #warnings}; never throws on a bad value. */
    public static Style parse(JsonObject root) {
        return new Style(new Reader(root));
    }

    private Style(Reader r) {
        for (int i = 0; i < 5; i++) {
            String k = "kinds." + KIND_KEYS[i];
            kinds[i] = new KindStyle(r.hex(k + ".halo", DEF_HALO[i]), r.rgb(k + ".lit", DEF_LIT[i]), (int) r.num(k + ".period", DEF_PERIOD[i]));
        }
        lampA = r.rgb("lamp.a", new int[] {255, 150, 50});
        lampB = r.rgb("lamp.b", new int[] {255, 56, 30});
        lampUnlit = r.rgb("lamp.unlit", new int[] {30, 14, 10});
        lampSpark = r.rgb("lamp.spark", new int[] {255, 255, 255});
        needle = r.rgb("needle", new int[] {196, 186, 160});
        needleShade = r.rgb("needle_shade", new int[] {5, 4, 4});
        needleShadeNext = r.num("air_needle_shade_next", 0.6);
        edgeLighten = r.num("edge_lighten", 0.3);
        edgeTexels = (int) r.num("edge_texels", 1);
        airFadeTexels = (int) r.num("air_fade_texels", 6);
        surgeSeconds = r.num("look.surge_seconds", 0.8);
        surgeGlow = r.num("look.surge_glow", 0.4);
        surgeStaleSeconds = r.num("look.surge_stale_seconds", 1.0);
        lightBase = r.num("look.light.base", 0.78);
        lightWarnDrop = r.num("look.light.warn_drop", 0.34);
        throbBase = r.num("look.light.throb_base", 0.05);
        throbWarn = r.num("look.light.throb_warn", 0.19);
        breathDim = r.num("look.light.breath_dim", 0.45);
        swell = r.num("look.light.swell", 0.035);
        flicker = r.num("look.light.flicker", 0.3);
        flickerRate = r.num("look.light.flicker_rate", 3.1);
        flickerFloor = r.num("look.light.flicker_floor", 0.55);
        flickerSpan = r.num("look.light.flicker_span", 0.45);
        bpmCalm = r.num("look.throb.bpm_calm", 50);
        bpmWorst = r.num("look.throb.bpm_worst", 100);
        missAbove = r.num("look.throb.miss_above", 0.6);
        missChance = r.num("look.throb.miss_chance", 0.2);
        peak1At = r.num("look.throb.peak1_at", 0.08);
        peak1Width = r.num("look.throb.peak1_width", 0.07);
        peak2At = r.num("look.throb.peak2_at", 0.3);
        peak2Width = r.num("look.throb.peak2_width", 0.08);
        peak2Gain = r.num("look.throb.peak2_gain", 0.6);
        breathCycle = r.num("look.breath.cycle_seconds", 8);
        breathRatio = r.num("look.breath.cycle_ratio", 0.15);
        breathWarnScale = r.num("look.breath.warn_scale", 0.85);
        airFrom = r.num("look.strain.air_from", 0.3);
        airAmp = r.num("look.strain.air_amp", 1.4);
        thirstFrom = r.num("look.strain.thirst_from", 0.7);
        thirstAmp = r.num("look.strain.thirst_amp", 0.8);
        minDepth = r.num("look.strain.min_depth", 0.35);
        hzA = r.num("look.strain.hz_a", 8.3);
        hzB = r.num("look.strain.hz_b", 7.1);
        mixA = r.num("look.strain.mix_a", 0.6);
        mixB = r.num("look.strain.mix_b", 0.4);
        phaseB = r.num("look.strain.phase_b", 1.3);
        lampBase = r.num("look.lamp_glow.base", 0.35);
        lampGain = r.num("look.lamp_glow.gain", 0.65);
        lampBreathFloor = r.num("look.lamp_glow.breath_floor", 0.35);
        lampBreathGain = r.num("look.lamp_glow.breath_gain", 0.65);
        sparkGain = r.num("look.lamp_glow.spark_gain", 0.35);
        sparkFloor = r.num("look.lamp_glow.spark_floor", 0.06);
        lampHalo = r.num("look.lamp_glow.halo", 0.45);
        lampHaloMin = r.num("look.lamp_glow.halo_min", 0.02);
        lampHaloRadius = (int) r.num("look.lamp_glow.halo_radius", 7);
        tubeBase = r.num("look.tube_halo.base", 0.03);
        tubeGain = r.num("look.tube_halo.gain", 0.09);
        tubeBreathFloor = r.num("look.tube_halo.breath_floor", 0.4);
        tubeBreathGain = r.num("look.tube_halo.breath_gain", 0.6);
        tubeHaloCount = Math.max(1, (int) r.num("look.tube_halo.count", 8));
        tubeHaloRadius = (int) r.num("look.tube_halo.radius", 14);
        texFrame = r.str("textures.frame", "castlelib:textures/gui/hud/frame_{file}.png");
        texFill = r.str("textures.fill", "castlelib:textures/gui/hud/fill_{file}.png");
        texOver = r.str("textures.over", "castlelib:textures/gui/hud/over_{file}.png");
        texLabel = r.str("textures.label", "castlelib:textures/gui/hud/label_{file}.png");
        texHalo = r.str("textures.halo", "castlelib:textures/gui/hud/halo.png");
        warnings = List.copyOf(r.warnings);
    }

    /** Every value as one string: two styles with the same numbers have the same canonical form. */
    public String canonical() {
        StringBuilder b = new StringBuilder();
        for (KindStyle k : kinds) {
            b.append(k.halo).append(',').append(k.litR).append(',').append(k.litG).append(',').append(k.litB).append(',').append(k.period).append(';');
        }
        for (int[] c : new int[][] {lampA, lampB, lampUnlit, lampSpark, needle, needleShade}) {
            b.append(c[0]).append(',').append(c[1]).append(',').append(c[2]).append(';');
        }
        b.append(needleShadeNext).append(';').append(edgeLighten).append(';').append(edgeTexels).append(';').append(airFadeTexels).append(';');
        for (double d : new double[] {surgeSeconds, surgeGlow, surgeStaleSeconds,lightBase, lightWarnDrop, throbBase, throbWarn, breathDim, swell, flicker,
                flickerRate, flickerFloor, flickerSpan, bpmCalm, bpmWorst, missAbove, missChance, peak1At, peak1Width, peak2At, peak2Width,
                peak2Gain, breathCycle, breathRatio, breathWarnScale, airFrom, airAmp, thirstFrom, thirstAmp, minDepth, hzA, hzB, mixA, mixB,
                phaseB, lampBase, lampGain, lampBreathFloor, lampBreathGain, sparkGain, sparkFloor, lampHalo, lampHaloMin, lampHaloRadius,
                tubeBase, tubeGain, tubeBreathFloor, tubeBreathGain, tubeHaloCount, tubeHaloRadius}) {
            b.append(d).append(';');
        }
        return b.append(texFrame).append(texFill).append(texOver).append(texLabel).append(texHalo).toString();
    }

    /** Dotted-path reads with a default and a warning per fallback. */
    private static final class Reader {
        final JsonObject root;
        final List<String> warnings = new ArrayList<>();

        Reader(JsonObject root) {
            this.root = root;
        }

        @Nullable
        JsonElement find(String path) {
            JsonElement e = root;
            for (String part : path.split("\\.")) {
                if (!(e instanceof JsonObject o) || !o.has(part)) {
                    return null;
                }
                e = o.get(part);
            }
            return e;
        }

        double num(String path, double def) {
            JsonElement e = find(path);
            if (e != null && e.isJsonNull() && path.endsWith(".period")) {
                return 0; // health and armour have no swell: the generator writes null
            }
            if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) {
                return e.getAsDouble();
            }
            warnings.add(path + (e == null ? " missing" : " is not a number") + ", default " + def);
            return def;
        }

        String str(String path, String def) {
            JsonElement e = find(path);
            if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
                return e.getAsString();
            }
            warnings.add(path + (e == null ? " missing" : " is not a string") + ", default " + def);
            return def;
        }

        int hex(String path, int def) {
            JsonElement e = find(path);
            if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
                String s = e.getAsString();
                try {
                    return Integer.parseInt(s.startsWith("#") ? s.substring(1) : s, 16) & 0xFFFFFF;
                } catch (NumberFormatException ignored) {
                    // falls through to the warning
                }
            }
            warnings.add(path + (e == null ? " missing" : " is not a #rrggbb colour") + ", default");
            return def;
        }

        int[] rgb(String path, int[] def) {
            JsonElement e = find(path);
            if (e != null && e.isJsonArray() && e.getAsJsonArray().size() == 3) {
                try {
                    int[] c = new int[3];
                    for (int i = 0; i < 3; i++) {
                        c[i] = Math.max(0, Math.min(255, e.getAsJsonArray().get(i).getAsInt()));
                    }
                    return c;
                } catch (RuntimeException ignored) {
                    // falls through to the warning
                }
            }
            warnings.add(path + (e == null ? " missing" : " is not [r, g, b]") + ", default");
            return def;
        }
    }
}
