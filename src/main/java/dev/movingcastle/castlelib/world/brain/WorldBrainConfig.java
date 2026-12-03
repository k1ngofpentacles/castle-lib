package dev.movingcastle.castlelib.world.brain;

import net.neoforged.neoforge.common.ModConfigSpec;

/** The world brain's SERVER config ({@code castlelib-server.toml}). Off means no listener does work. */
public final class WorldBrainConfig {
    public static final String FILE = "castlelib-server.toml";
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue ENABLED;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("worldBrain");
        ENABLED = b.comment("Castle Lib's world brain (animal ecology and wildlife events). Off: nothing is indexed and no goal is added.")
                .define("enabled", true);
        b.pop();
        SPEC = b.build();
    }

    private WorldBrainConfig() {
    }

    /** The switch; true while the config has not loaded yet (the file loads with the server, before any level). */
    public static boolean enabled() {
        return !SPEC.isLoaded() || ENABLED.get();
    }
}
