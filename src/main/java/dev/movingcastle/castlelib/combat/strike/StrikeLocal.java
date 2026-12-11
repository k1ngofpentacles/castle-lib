package dev.movingcastle.castlelib.combat.strike;

/**
 * The attacker's own strike bookkeeping on the client (lq-344 S3b), pure so it tests headless: the side counter, the pending
 * window and the recharge maths.
 *
 * <p>Side counter: advances for each own strike the server will also queue (a click on a living target, an instant smash),
 * not for a click on nothing; the refusal payload carries the server's next side, which replaces ours. Pending window: W
 * ticks from the click; a second attack press inside it is dropped. Recharge: 0 right after a click and 1 when charged.
 */
public final class StrikeLocal {
    private int counter;
    private long pendingUntil = Long.MIN_VALUE;

    /** The side the next queued strike carries (0 or 1). */
    public int nextSide() {
        return counter & 1;
    }

    /** A strike the server will queue: returns its side, advances the counter, marks pending for {@code windup} ticks from {@code now}. */
    public int queue(long now, int windup) {
        int side = counter & 1;
        counter++;
        pendingUntil = now + windup;
        return side;
    }

    /** An instant smash (the server attacks at once): returns its side, advances the counter, marks nothing pending. */
    public int instant() {
        int side = counter & 1;
        counter++;
        return side;
    }

    /** A click on nothing: the side is not advanced (the server never sees it); pending for {@code windup} ticks. */
    public int miss(long now, int windup) {
        pendingUntil = now + windup;
        return counter & 1;
    }

    /** True while an own strike's wind-up runs ({@code now} before click + W). */
    public boolean pending(long now) {
        return now < pendingUntil;
    }

    /** The server's real length for the blow that started at {@code start} (combat slice 1c): the pending window ends {@code ticks} after it. */
    public void retime(long start, int ticks) {
        pendingUntil = start + ticks;
    }

    public void clearPending() {
        pendingUntil = Long.MIN_VALUE;
    }

    /** The server refused a click: its counter replaces ours (only its low bit is known) and nothing is pending. */
    public void refused(int serverNextSide) {
        counter = serverNextSide & 1;
        pendingUntil = Long.MIN_VALUE;
    }

    public void reset() {
        counter = 0;
        pendingUntil = Long.MIN_VALUE;
    }

    // ---- the recharge state (castlelib:recharge) ----

    /**
     * The charge of someone whose ticker is not synced: ticks since the last restart over the attack delay
     * ({@code 20 / attack speed} ticks), 0..1. An attack speed of 0 or less reads as 1 tick of delay.
     */
    public static float remote(double ticksSinceRestart, double attackSpeed) {
        double delay = attackSpeed > 0 ? 20.0 / attackSpeed : 1.0;
        double v = ticksSinceRestart / delay;
        return v <= 0 ? 0F : v >= 1 ? 1F : (float) v;
    }

    /** The last restart: the later of the strike signal's arrival and the vanilla swing's start (either may be absent: negative). */
    public static long lastRestart(long strikeArrival, long swingStart) {
        return Math.max(strikeArrival, swingStart);
    }
}
