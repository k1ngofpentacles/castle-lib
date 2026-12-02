package dev.movingcastle.castlelib.physiology.restore;

/**
 * Timed rate multipliers on the body (the {@code timed} verb, §7.2). Each modifier runs from one server tick to another;
 * modifiers on the same stat combine by product. Read lazily: the body asks for the scaled time between two stamps when it
 * brings a value to now, so nothing ticks. The one seam step 3 replaces with {@code BodyModifiers} (build note "Step 3").
 */
public interface TimedModifiers {
    /** The product of the multipliers on {@code stat} running at tick {@code at} (1 when none). */
    double multiplier(TimedStat stat, long at);

    /**
     * The clock time {@code stat} sees between ticks {@code from} and {@code to}: the integral of {@link #multiplier}. Equal to
     * {@code to - from} with no modifier; 0 when {@code to <= from}.
     */
    double scaledTicks(TimedStat stat, long from, long to);

    /** The first tick {@code t >= from} with {@code scaledTicks(stat, from, t) >= effective} (the inverse, for due times). */
    long reachAt(TimedStat stat, long from, double effective);

    /** Adds a modifier on {@code stat}, {@code multiplier > 0}, running over {@code [from, until)}. */
    void add(TimedStat stat, double multiplier, long from, long until);
}
