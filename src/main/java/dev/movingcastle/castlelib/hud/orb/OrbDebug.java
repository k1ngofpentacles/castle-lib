package dev.movingcastle.castlelib.hud.orb;

import java.util.ArrayList;
import java.util.List;

/**
 * The harness override for the orb, parsed from system properties (pure; no Minecraft classes).
 * {@code castlelib.debug.orb} = {@code air=<t -8..8>,body=<F>[,violet=1]}, several states separated by {@code ;};
 * {@code castlelib.debug.orb.step=<client ticks>} (default 40) switches to the next state every that many ticks;
 * {@code castlelib.debug.orb.violet=true} turns the second-tenancy look on for every state that does not say {@code violet=}.
 */
public final class OrbDebug {
    public static final String PROP = "castlelib.debug.orb";
    public static final String PROP_STEP = "castlelib.debug.orb.step";
    public static final String PROP_VIOLET = "castlelib.debug.orb.violet";
    public static final int DEFAULT_STEP = 40;

    /** One forced state; {@code violet}: -1 = use the flag, 0 = off, 1 = on. */
    public record State(double air, double bodyF, int violet) {
    }

    private OrbDebug() {
    }

    /** Parses a spec; unparsable entries are skipped (an unknown key, a missing value). Never null. */
    public static List<State> parse(String spec) {
        List<State> out = new ArrayList<>();
        if (spec == null) {
            return out;
        }
        for (String part : spec.split(";")) {
            double air = 0.0;
            double body = 98.6;
            int violet = -1;
            boolean ok = !part.isBlank();
            for (String kv : part.split(",")) {
                String[] p = kv.trim().split("=", 2);
                if (p.length != 2) {
                    continue;
                }
                try {
                    switch (p[0].trim()) {
                        case "air" -> air = Math.max(-8.0, Math.min(8.0, Double.parseDouble(p[1].trim())));
                        case "body" -> body = Double.parseDouble(p[1].trim());
                        case "violet" -> violet = truthy(p[1]) ? 1 : 0;
                        default -> {
                        }
                    }
                } catch (NumberFormatException e) {
                    ok = false;
                }
            }
            if (ok) {
                out.add(new State(air, body, violet));
            }
        }
        return out;
    }

    private static boolean truthy(String s) {
        String t = s.trim();
        return t.equals("1") || t.equalsIgnoreCase("true");
    }

    /** Index of the state shown after {@code ticksSinceFirstDraw} ticks, wrapping. */
    public static int index(int count, int step, long ticksSinceFirstDraw) {
        if (count <= 1 || step <= 0) {
            return 0;
        }
        return (int) ((ticksSinceFirstDraw / step) % count);
    }

    /** The step from its property text; the default when absent or bad. */
    public static int step(String text) {
        if (text == null) {
            return DEFAULT_STEP;
        }
        try {
            int v = Integer.parseInt(text.trim());
            return v > 0 ? v : DEFAULT_STEP;
        } catch (NumberFormatException e) {
            return DEFAULT_STEP;
        }
    }
}
