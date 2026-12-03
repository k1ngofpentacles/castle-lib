package dev.movingcastle.castlelib.compat.stream.tend;

/**
 * Every number of tending the sapling. Fixed by the council ledger {@code docs/agents/council/2026-12-03-axe.md}, "Part 3",
 * "Numbers fixed" (a step is one ring of trunk, at most 40 pulses, a 1-second pause, ends at base radius 8) and by
 * brief castle-lib-stream-p3 (aim tolerance). Not provisional.
 */
public final class StreamTuning {
    /** The pour ends when the base trunk radius reaches this (DT radius units 1..8). */
    public static final int END_RADIUS = 8;
    /**
     * A burst is at most this many growth pulses (one a tick). A step is one paid ring: a burst that ends without the ring
     * pauses {@link #PAUSE_TICKS} and bursts again for the same ring, no new charge. Reason (lane executive, after the p3 test:
     * about half of greatwood holds ended at radius 6-7 under a single 40-pulse burst).
     */
    public static final int MAX_PULSES = 40;
    /** The pour ends when this many bursts in a row (120 pulses) bring no ring. */
    public static final int MAX_BURSTS = 3;
    /** Pause between two steps, ticks. */
    public static final int PAUSE_TICKS = 20;
    /** The pour ends after more than this many consecutive ticks with the aim off the tree. */
    public static final int AIM_LOSS_TICKS = 10;
    /**
     * The aimed block (leaves included) counts as on the tree within this many blocks horizontally of the trunk column... Widened
     * from 1 (lane executive, after the p3 test: leaves grow into the line of sight and are off a 1-block column).
     */
    public static final int AIM_HORIZONTAL = 6;
    /** ... from this many blocks below the sapling block (1 below the soil) ... */
    public static final int AIM_DOWN = 2;
    /** ... up to this many above it (was 12). */
    public static final int AIM_UP = 24;
    /** Client placeholder: bubble particles spawned a tick. */
    public static final int CLIENT_PARTICLES_PER_TICK = 2;

    private StreamTuning() {
    }
}
