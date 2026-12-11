package dev.movingcastle.castlelib.hud;

import dev.movingcastle.castlelib.hud.orb.OrbMath;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * CLIENT config {@code castlelib-hud-client.toml}: the HUD instruments' options (user, round 5: thresholds as settings).
 * Holds no client classes; {@code CastleLib} registers it on the client only.
 */
public final class HudConfig {
    public static final String FILE = "castlelib-hud-client.toml";
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue HUD_INSTRUMENTS;
    public static final ModConfigSpec.DoubleValue HUD_WARN_AT;
    public static final ModConfigSpec.DoubleValue HUD_WORST_AT;
    public static final ModConfigSpec.BooleanValue TEMPERATURE_ORB;
    public static final ModConfigSpec.DoubleValue ORB_WARN_COLD_F;
    public static final ModConfigSpec.DoubleValue ORB_WARN_HOT_F;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        HUD_INSTRUMENTS = b.comment("Draw health, armour, hunger and air as the bronze-capped glass instruments in place of the vanilla rows. Off (the default) = the vanilla rows.")
                .define("hud_instruments", false);
        HUD_WARN_AT = b.comment("An instrument starts to warn under this fraction of its level (lamp, breathing light, glow).")
                .defineInRange("hud_warn_at", InstrumentMath.WARN_FROM, 0.0, 1.0);
        HUD_WORST_AT = b.comment("The warning is at its worst at this fraction (below hud_warn_at).")
                .defineInRange("hud_worst_at", InstrumentMath.WORST_AT, 0.0, 1.0);
        TEMPERATURE_ORB = b.comment("The temperature orb replaces Homeostatic's temperature blob (needs Homeostatic and hud_instruments on; with the vanilla rows Homeostatic's own blob stays). Its colour is the air; the body speaks through a shiver with frost (cold) and a whirling flame (heat).")
                .define("temperature_orb", true);
        ORB_WARN_COLD_F = b.comment("Body temperature in degrees F under which the orb starts to shiver and frost (harm begins at 95.0 F).")
                .defineInRange("orb_warn_cold_f", OrbMath.WARN_COLD_F, 95.1, 98.5);
        ORB_WARN_HOT_F = b.comment("Body temperature in degrees F over which the orb starts to burn with flame (harm begins at 104.5 F).")
                .defineInRange("orb_warn_hot_f", OrbMath.WARN_HOT_F, 98.7, 104.4);
        SPEC = b.build();
    }

    private HudConfig() {
    }

    /** False means the vanilla rows. False until the config has loaded (0.8.6: off by default). */
    public static boolean instruments() {
        return SPEC.isLoaded() && HUD_INSTRUMENTS.get();
    }

    /**
     * True when the temperature orb replaces Homeostatic's blob: only with the HUD instruments on (USER 2026-12-11: the vanilla
     * rows keep Homeostatic's own grey bubble; without Homeostatic nothing is drawn). False until the config has loaded.
     */
    public static boolean temperatureOrb() {
        return instruments() && TEMPERATURE_ORB.get();
    }

    public static double orbWarnColdF() {
        return SPEC.isLoaded() ? ORB_WARN_COLD_F.get() : OrbMath.WARN_COLD_F;
    }

    public static double orbWarnHotF() {
        return SPEC.isLoaded() ? ORB_WARN_HOT_F.get() : OrbMath.WARN_HOT_F;
    }

    public static double warnAt() {
        return SPEC.isLoaded() ? HUD_WARN_AT.get() : InstrumentMath.WARN_FROM;
    }

    public static double worstAt() {
        return SPEC.isLoaded() ? HUD_WORST_AT.get() : InstrumentMath.WORST_AT;
    }
}
