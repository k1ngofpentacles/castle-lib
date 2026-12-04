package dev.movingcastle.castlelib.combat.dodge;

/**
 * How the player's own game learns that the server refused a predicted dodge (lq-344 S4, design castle-lib-animation-api section 16
 * audit row 5): the server sends nothing back on a refusal (a cooldown, a stagger, a stun, riding), so a predicted dodge clip is cut
 * when no confirming {@code castlelib:dodge} signal for the player arrives within {@link #TIMEOUT_TICKS} ticks. Pure: no Minecraft class.
 *
 * <p>Strikes need none of this: the strike's refusal payload covers them (S3a).
 */
public final class DodgeRefusal {
    /**
     * Ticks to wait for the confirming signal. PROVISIONAL(dodge-refusal-timeout): a GUESS, a 200 ms connection's round trip is 4 ticks
     * plus 2 of slack; the client config {@code dodge.predictionTimeoutTicks} defaults to it.
     */
    public static final int TIMEOUT_TICKS = 6;

    private DodgeRefusal() {
    }

    /**
     * True when the prediction made at {@code predictedAt} is to be cut at {@code now}: not confirmed ({@code confirmed} false) and
     * {@code timeout} ticks or more have passed.
     */
    public static boolean refused(long predictedAt, boolean confirmed, long now, int timeout) {
        return !confirmed && now - predictedAt >= Math.max(1, timeout);
    }
}
