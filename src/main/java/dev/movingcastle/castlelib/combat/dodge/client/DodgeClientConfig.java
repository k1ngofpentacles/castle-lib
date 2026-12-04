package dev.movingcastle.castlelib.combat.dodge.client;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * CLIENT config {@code castlelib-client.toml}, section {@code dodge} (card C-3, USER: "left alt or double-tap; configurable,
 * left alt default"). Holds no client classes, so the {@code CastleLib} constructor can name it; it registers it on the
 * client only.
 */
public final class DodgeClientConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue DOUBLE_TAP;
    public static final ModConfigSpec.IntValue DOUBLE_TAP_TICKS;
    public static final ModConfigSpec.IntValue PREDICTION_TIMEOUT_TICKS;
    public static final ModConfigSpec.BooleanValue CAST_POSES_DEFAULT;

    /** {@code castPoses.thaumaturgeDefault}: true until the config has loaded (the default). */
    public static boolean castPosesDefault() {
        return !SPEC.isLoaded() || CAST_POSES_DEFAULT.get();
    }

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("dodge");
        DOUBLE_TAP = b.comment("Also dodge on a double tap of a movement key (forward, back, left, right), in that direction."
                        + " The dodge key keeps working.")
                .define("doubleTap", false);
        DOUBLE_TAP_TICKS = b.comment("Most ticks between the two taps of a double tap (GUESS).")
                .defineInRange("doubleTapTicks", 7, 2, 20);
        // lq-344 S4, PROVISIONAL(dodge-refusal-timeout): the default is DodgeRefusal.TIMEOUT_TICKS, a GUESS
        PREDICTION_TIMEOUT_TICKS = b.comment("Ticks to wait for the server's dodge signal before a predicted dodge clip is cut as refused (GUESS).")
                .defineInRange("predictionTimeoutTicks", dev.movingcastle.castlelib.combat.dodge.DodgeRefusal.TIMEOUT_TICKS, 2, 40);
        b.pop();
        // lq-197 (card C-2, USER): Thaumaturge's own channelled wand spells get the pointing pose too (third person only).
        b.push("castPoses");
        CAST_POSES_DEFAULT = b.comment("Channelled wand spells with no casts file get the pointing pose (third person only).")
                .define("thaumaturgeDefault", true);
        b.pop();
        SPEC = b.build();
    }

    private DodgeClientConfig() {
    }

    /** Whether double-tap dodging is on (false until the config has loaded). */
    public static boolean doubleTap() {
        return SPEC.isLoaded() && DOUBLE_TAP.get();
    }

    public static int doubleTapTicks() {
        return SPEC.isLoaded() ? DOUBLE_TAP_TICKS.get() : 7;
    }

    /** Ticks to wait for the confirming dodge signal (6 until the config has loaded). */
    public static int predictionTimeoutTicks() {
        return SPEC.isLoaded() ? PREDICTION_TIMEOUT_TICKS.get() : dev.movingcastle.castlelib.combat.dodge.DodgeRefusal.TIMEOUT_TICKS;
    }
}
