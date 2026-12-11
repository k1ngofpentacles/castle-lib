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
    private static final ModConfigSpec.BooleanValue SIDE_CUTS;
    private static final ModConfigSpec.DoubleValue MOVEMENT_SHARE;
    private static volatile Mode override;
    private static volatile Boolean sideCutsOverride;
    private static volatile Double shareOverride;

    /** Combat slice 1c, PROVISIONAL(combat-slice) (decisions.md:1056): the velocity along a claimed direction that counts, blocks a tick (a third of walking). */
    public static final double DEFAULT_MOVEMENT_SHARE = 0.07;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("combat");
        MODE = b.comment("Melee wind-up: a click queues the blow, which lands a few ticks later. off | players | players_and_mobs "
                + "(players_and_mobs: the monsters a mob_strikes data file names wind up too).")
                .defineEnum("strikeWindup", Mode.OFF);
        SIDE_CUTS = b.comment("Sword and mace side cuts: a click made while moving left or right throws a side cut. false: sideways movement "
                + "counts as standing. PROVISIONAL(combat-slice) (decisions.md:1058).")
                .define("sideCuts", true);
        MOVEMENT_SHARE = b.comment("Movement at a click: a claimed direction counts when the player's velocity along it is at least this many "
                + "blocks a tick (about a third of walking speed). PROVISIONAL(combat-slice) (decisions.md:1056).")
                .defineInRange("movementShare", DEFAULT_MOVEMENT_SHARE, 0.0, 1.0);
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

    /** Whether side cuts exist (default true; true until the file has loaded). */
    public static boolean sideCuts() {
        Boolean o = sideCutsOverride;
        if (o != null) {
            return o;
        }
        return !SPEC.isLoaded() || SIDE_CUTS.get();
    }

    /** The share of walking speed (blocks a tick) a claimed direction must reach. */
    public static double movementShare() {
        Double o = shareOverride;
        if (o != null) {
            return o;
        }
        return SPEC.isLoaded() ? MOVEMENT_SHARE.get() : DEFAULT_MOVEMENT_SHARE;
    }

    /** Tests: forces the side-cut switch; {@code null} restores the file's. */
    public static void setSideCutsOverride(Boolean on) {
        sideCutsOverride = on;
    }

    /** Tests: forces the movement share; {@code null} restores the file's. */
    public static void setShareOverride(Double share) {
        shareOverride = share;
    }

    /** Tests: forces a mode; {@code null} restores the file's. */
    public static void setOverride(Mode mode) {
        override = mode;
    }
}
