package dev.movingcastle.castlelib.combat.strike;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * {@code combat.strikeWindup = off | players | players_and_mobs} (design castle-lib-strike-windup section 8, lane call of
 * the four seats): SERVER config {@code castlelib-combat-server.toml}. Default {@code off}: a pack that installs Castle Lib
 * for something else gets no wind-up. {@code players_and_mobs} also winds up the monsters a {@code mob_strikes} file names (lq-344 S4).
 */
public final class StrikeConfig {
    public static final String FILE = "castlelib-combat-server.toml";

    public enum Mode {
        OFF, PLAYERS, PLAYERS_AND_MOBS
    }

    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.EnumValue<Mode> MODE;
    private static volatile Mode override;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("combat");
        MODE = b.comment("Melee wind-up: a click queues the blow, which lands a few ticks later. off | players | players_and_mobs "
                + "(players_and_mobs: the monsters a mob_strikes data file names wind up too).")
                .defineEnum("strikeWindup", Mode.OFF);
        b.pop();
        SPEC = b.build();
    }

    private StrikeConfig() {
    }

    public static void init(ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, SPEC, FILE);
    }

    /** The mode; {@code OFF} until the file has loaded (it loads with the server). */
    public static Mode mode() {
        Mode o = override;
        if (o != null) {
            return o;
        }
        return SPEC.isLoaded() ? MODE.get() : Mode.OFF;
    }

    public static boolean playersOn() {
        return mode() != Mode.OFF;
    }

    /** Tests: forces a mode; {@code null} restores the file's. */
    public static void setOverride(Mode mode) {
        override = mode;
    }
}
