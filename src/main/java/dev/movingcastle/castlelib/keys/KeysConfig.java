package dev.movingcastle.castlelib.keys;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * CLIENT config {@code castlelib-keys-client.toml} (its own file: the {@code castlelib-client.toml} section belongs to
 * dodge, which is leaving). Holds no client classes; {@code CastleLib} registers it on the client only.
 */
public final class KeysConfig {
    public static final String FILE = "castlelib-keys-client.toml";
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue SHOW_LEGACY_MENU_KEYS;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("keybinds");
        SHOW_LEGACY_MENU_KEYS = b.comment("Show the old per-menu keys (unbound by default) in Controls and let them work."
                        + " The single menu key replaces them; they obey their menu's availability rule either way.")
                .define("showLegacyMenuKeys", false);
        b.pop();
        SPEC = b.build();
    }

    private KeysConfig() {
    }

    /** Whether legacy per-menu keys are shown (false until the config has loaded). */
    public static boolean showLegacyMenuKeys() {
        return SPEC.isLoaded() && SHOW_LEGACY_MENU_KEYS.get();
    }
}
