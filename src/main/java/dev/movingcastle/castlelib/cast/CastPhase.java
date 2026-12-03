package dev.movingcastle.castlelib.cast;

/**
 * The phase logic of one caster's pose, pure: fed one boolean per client tick (is the caster casting), it says which
 * pose to start. IDLE, WINDUP (for {@code windupTicks}), HOLD (while casting), RELEASE (for {@code releaseTotal}
 * ticks, then IDLE). Stopping before the wind-up ends goes straight to RELEASE; starting again while releasing
 * restarts the wind-up.
 */
public final class CastPhase {
    public enum Phase { IDLE, WINDUP, HOLD, RELEASE }

    /** What the driver must do after this tick. */
    public enum Step { NONE, START_WINDUP, START_HOLD, START_RELEASE }

    private Phase phase = Phase.IDLE;
    private int counter;
    private int windupTicks;
    private int releaseTotal;
    private int startTick;

    public Phase phase() {
        return phase;
    }

    public boolean idle() {
        return phase == Phase.IDLE;
    }

    /** Sets the durations of the kind in use; call before the tick that starts a wind-up. */
    public void configure(int windupTicks, int releaseTotal) {
        this.windupTicks = Math.max(0, windupTicks);
        this.releaseTotal = Math.max(0, releaseTotal);
    }

    /** Entity tickCount at which the current phase started. */
    public int startTick() {
        return startTick;
    }

    /** Length in ticks of the current phase, -1 for HOLD (open ended) and for IDLE. */
    public int length() {
        return switch (phase) {
            case WINDUP -> windupTicks;
            case RELEASE -> releaseTotal;
            default -> -1;
        };
    }

    /** One client tick; {@code tickCount} is the entity's, recorded as the start of any phase that begins now. */
    public Step tick(boolean casting, int tickCount) {
        Step step = step(casting);
        if (step != Step.NONE) startTick = tickCount;
        return step;
    }

    private Step step(boolean casting) {
        switch (phase) {
            case IDLE:
                if (!casting) return Step.NONE;
                phase = Phase.WINDUP;
                counter = 0;
                return Step.START_WINDUP;
            case WINDUP:
                if (!casting) return release();
                if (++counter >= windupTicks) {
                    phase = Phase.HOLD;
                    return Step.START_HOLD;
                }
                return Step.NONE;
            case HOLD:
                return casting ? Step.NONE : release();
            case RELEASE:
                if (casting) {
                    phase = Phase.WINDUP;
                    counter = 0;
                    return Step.START_WINDUP;
                }
                if (++counter >= releaseTotal) phase = Phase.IDLE;
                return Step.NONE;
            default:
                return Step.NONE;
        }
    }

    private Step release() {
        phase = Phase.RELEASE;
        counter = 0;
        return Step.START_RELEASE;
    }
}
