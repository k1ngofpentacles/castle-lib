package dev.movingcastle.castlelib.keys;

import dev.movingcastle.castlelib.keys.wheel.MenuKeyLogic;
import dev.movingcastle.castlelib.keys.wheel.WheelPlacement;
import dev.movingcastle.castlelib.keys.wheel.WheelStyle;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * CLIENT config {@code castlelib-keys-client.toml} (its own file: the {@code castlelib-client.toml} section belongs to
 * dodge, which is leaving). Holds no client classes; {@code CastleLib} registers it on the client only.
 */
public final class KeysConfig {
    public static final String FILE = "castlelib-keys-client.toml";
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue SHOW_LEGACY_MENU_KEYS;
    public static final ModConfigSpec.EnumValue<WheelStyle> WHEEL_STYLE;
    public static final ModConfigSpec.EnumValue<WheelPlacement> WHEEL_PLACEMENT;
    public static final ModConfigSpec.DoubleValue HOLD_SECONDS;
    public static final ModConfigSpec.DoubleValue FADE_IN_SECONDS;
    public static final ModConfigSpec.DoubleValue FADE_OUT_SECONDS;
    public static final ModConfigSpec.IntValue DEAD_ZONE_PX;
    public static final ModConfigSpec.IntValue CLAMP_PX;
    public static final ModConfigSpec.DoubleValue HYSTERESIS_DEG;
    /** Smooth joints part 6: {@code rig.rig_seats}, one of always (default) / posed / off. */
    public static final ModConfigSpec.ConfigValue<String> RIG_SEATS;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("keybinds");
        SHOW_LEGACY_MENU_KEYS = b.comment("Show the old per-menu keys (unbound by default) in Controls and let them work."
                        + " The single menu key replaces them; they obey their menu's availability rule either way.")
                .define("showLegacyMenuKeys", false);
        b.pop();
        b.push("menuWheel");
        WHEEL_STYLE = b.comment("Skin of the menu wheel: astrolabe, bound_circle or gauge. Only astrolabe is built so far;"
                + " the others fall back to it with one warning.")
                .defineEnum("style", WheelStyle.ASTROLABE);
        WHEEL_PLACEMENT = b.comment("Where the wheel stands: hotbar (above the hotbar), centre, top_left, top_right,"
                + " bottom_left, bottom_right.")
                .defineEnum("placement", WheelPlacement.HOTBAR);
        HOLD_SECONDS = b.comment("Seconds the menu key must be held before the wheel opens (shorter = tap).")
                .defineInRange("holdThresholdSeconds", 0.12, 0.0, 2.0);
        FADE_IN_SECONDS = b.defineInRange("fadeInSeconds", 0.15, 0.0, 2.0);
        FADE_OUT_SECONDS = b.defineInRange("fadeOutSeconds", 0.1, 0.0, 2.0);
        DEAD_ZONE_PX = b.comment("Mouse movement (screen px) below which nothing is picked; releasing there cancels.")
                .defineInRange("deadZonePx", 20, 0, 200);
        CLAMP_PX = b.comment("The accumulated mouse vector is clamped to this length so a reversal is quick.")
                .defineInRange("clampPx", 48, 1, 400);
        HYSTERESIS_DEG = b.comment("A change to a neighbouring slot needs the direction past the shared edge by this many degrees.")
                .defineInRange("hysteresisDeg", 4.0, 0.0, 45.0);
        b.pop();
        b.push("rig");
        RIG_SEATS = b.comment("Seated limb roots (shoulder and hip) on every player you can see: always (default), posed (only on a limb a Castle Lib pose moves), off (vanilla limbs; a switch for a clash with another mod).")
                .define("rig_seats", "always", o -> o instanceof String s && (s.equals("always") || s.equals("posed") || s.equals("off")));
        b.pop();
        SPEC = b.build();
    }

    private KeysConfig() {
    }

    /** Wheel timing and picking numbers; the defaults until the config has loaded. */
    public static MenuKeyLogic.Params wheelParams() {
        if (!SPEC.isLoaded()) {
            return MenuKeyLogic.Params.DEFAULT;
        }
        return new MenuKeyLogic.Params(HOLD_SECONDS.get(), FADE_IN_SECONDS.get(), FADE_OUT_SECONDS.get(),
                DEAD_ZONE_PX.get(), CLAMP_PX.get(), HYSTERESIS_DEG.get());
    }

    /** The configured skin as written (the draw side falls back to astrolabe for unbuilt ones). */
    public static WheelStyle wheelStyle() {
        return SPEC.isLoaded() ? WHEEL_STYLE.get() : WheelStyle.ASTROLABE;
    }

    public static WheelPlacement wheelPlacement() {
        return SPEC.isLoaded() ? WHEEL_PLACEMENT.get() : WheelPlacement.HOTBAR;
    }

    /** Whether legacy per-menu keys are shown (false until the config has loaded). */
    public static boolean showLegacyMenuKeys() {
        return SPEC.isLoaded() && SHOW_LEGACY_MENU_KEYS.get();
    }
}
