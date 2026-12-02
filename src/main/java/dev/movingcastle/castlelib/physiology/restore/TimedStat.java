package dev.movingcastle.castlelib.physiology.restore;

/**
 * The body rates a {@code timed} restorative verb multiplies (§7.2; build note "Restoratives"). Each is a rate on a real-time
 * clock (server ticks): a multiplier of 2 runs that clock twice as fast while the modifier lasts. Step 3 moves these onto
 * {@code BodyModifiers} stats.
 */
public enum TimedStat {
    /** Strain clearing (§7.2 rule 2: cleared faster, never erased). */
    STRAIN_CLEAR("strain_clear"),
    /** Reserve refill. */
    RESERVE_REFILL("reserve_refill"),
    /** Glycogen burned by a fight's work, read when the crash lands. */
    GLYCOGEN_BURN("glycogen_burn"),
    /** Adrenaline fall (Relaxing Tobacco: the crash comes sooner, the debt unchanged). */
    ADRENALINE_FALL("adrenaline_fall");

    private final String key;

    TimedStat(String key) {
        this.key = key;
    }

    /** The JSON name. */
    public String key() {
        return key;
    }

    /** The stat of a JSON name, or null. */
    public static TimedStat byKey(String key) {
        for (TimedStat s : values()) {
            if (s.key.equals(key)) {
                return s;
            }
        }
        return null;
    }
}
