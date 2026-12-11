package dev.movingcastle.castlelib.hud;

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

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        HUD_INSTRUMENTS = b.comment("Draw health, armour, hunger and air as the bronze-capped glass instruments in place of the vanilla rows. Off (the default) = the vanilla rows.")
                .define("hud_instruments", false);
        HUD_WARN_AT = b.comment("An instrument starts to warn under this fraction of its level (lamp, breathing light, glow).")
                .defineInRange("hud_warn_at", InstrumentMath.WARN_FROM, 0.0, 1.0);
        HUD_WORST_AT = b.comment("The warning is at its worst at this fraction (below hud_warn_at).")
                .defineInRange("hud_worst_at", InstrumentMath.WORST_AT, 0.0, 1.0);
        SPEC = b.build();
    }

    private HudConfig() {
    }

    /** False means the vanilla rows. False until the config has loaded (0.8.6: off by default). */
    public static boolean instruments() {
        return SPEC.isLoaded() && HUD_INSTRUMENTS.get();
    }

    public static double warnAt() {
        return SPEC.isLoaded() ? HUD_WARN_AT.get() : InstrumentMath.WARN_FROM;
    }

    public static double worstAt() {
        return SPEC.isLoaded() ? HUD_WORST_AT.get() : InstrumentMath.WORST_AT;
    }
}
