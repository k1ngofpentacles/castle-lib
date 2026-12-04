package dev.movingcastle.castlelib.combat.strike;

/**
 * The pure rules of a strike click that the server ({@link Strikes#intercept}) and the attacker's own client
 * ({@code StrikeClient}, lq-344 S3b) share, so both queue the same clicks and read the same length. No Minecraft class.
 */
public final class StrikeClicks {
    /** Longest wind-up in ticks (the server's clock ring has 32 buckets). */
    public static final int MAX_WINDUP = 31;

    private StrikeClicks() {
    }

    /**
     * True when the click is vanilla at once (nothing queued): the mode is off, the attacker is a fake player, the target is
     * not a living entity or is in {@code castlelib:instant_strike_targets}, the hand is empty or its item is in
     * {@code castlelib:instant_strike}, the held item has no wind-up, or the attacker is gliding.
     */
    public static boolean instant(boolean modeOn, boolean fake, boolean livingTarget, boolean instantTarget, boolean emptyHand,
                                  boolean instantItem, int windup, boolean gliding) {
        return !modeOn || fake || !livingTarget || instantTarget || emptyHand || instantItem || windup <= 0 || gliding;
    }

    /**
     * A bare-hand punch at a living target that sends the strike signals at once (lq-344 S3f, {@code DECIDED(bare-hand-strike-signal)}):
     * strikes on for players, a real player, a living target not in {@code castlelib:instant_strike_targets}, an empty main hand,
     * not gliding. Only signals: vanilla's attack still runs at the click. The server and the attacker's client both ask it.
     */
    public static boolean fist(boolean playersOn, boolean fakePlayer, boolean livingTarget, boolean instantTarget, boolean emptyHand,
                               boolean gliding) {
        return playersOn && !fakePlayer && livingTarget && !instantTarget && emptyHand && !gliding;
    }

    /** The wind-up before scaling: a smash click with a named smash wind-up (0 or more) uses it, every other click the item's W. */
    public static int baseWindup(boolean smash, int windup, int smashWindup) {
        return smash && smashWindup >= 0 ? smashWindup : windup;
    }

    /**
     * lq-398 (brief: jump-crit): a crit click is not a smash and vanilla's crit test holds at the click: charged, the air and fall
     * conditions with a living target ({@code StrikeVariant.critConditions}), not sprinting (vanilla's {@code flag2}).
     */
    public static boolean critClick(boolean smash, boolean charged, boolean critConditions, boolean sprinting) {
        return !smash && charged && critConditions && !sprinting;
    }

    /**
     * The wind-up before scaling with the crit case: a smash click with a named smash wind-up uses it (a smash beats a crit), a crit
     * click uses {@code critWindup}, every other click the item's W.
     */
    public static int baseWindup(boolean smash, boolean crit, int windup, int smashWindup, int critWindup) {
        if (smash && smashWindup >= 0) {
            return smashWindup;
        }
        return crit && !smash ? critWindup : windup;
    }

    /**
     * An instant blow: a smash or a crit click whose base wind-up is 0 (the server attacks at once, so vanilla's crit test holds, and
     * sends strike now and strike_land after). {@link #instantSmash} is the smash-only form.
     */
    public static boolean instantBlow(boolean smash, boolean crit, int baseWindup) {
        return (smash || crit) && baseWindup == 0;
    }

    /** {@code base x scale}, rounded and clamped to 1..{@link #MAX_WINDUP}. */
    public static int scaled(int base, double scale) {
        int w = Math.round((float) (base * scale));
        return Math.max(1, Math.min(MAX_WINDUP, w));
    }

    /** An instant smash: a smash click whose base wind-up is 0 (the server attacks at once and sends strike + strike_land 6). */
    public static boolean instantSmash(boolean smash, int baseWindup) {
        return smash && baseWindup == 0;
    }
}
