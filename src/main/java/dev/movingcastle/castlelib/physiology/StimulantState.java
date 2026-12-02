package dev.movingcastle.castlelib.physiology;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * The stimulant mask (§9.5, part 2c3; body codec key {@code stimulant}): while it runs, penalties read {@code fatigue} as
 * {@link #held}, the value at the mask's start; the stored fatigue keeps accumulating underneath and shows again unchanged
 * when the mask ends. Real clock (server ticks, as a mob effect runs). BODY scope: a death clears it.
 */
public final class StimulantState {
    /** Server tick the mask ends; 0 = none. */
    long until;
    /** Fatigue as at the mask's start (what penalties read while it runs). */
    double held;

    /** Whether the mask runs at server tick {@code now}. */
    boolean active(long now) {
        return until > 0 && until > now;
    }

    void clear() {
        until = 0;
        held = 0;
    }

    void copyFrom(StimulantState o) {
        until = o.until;
        held = o.held;
    }

    static final Codec<StimulantState> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.LONG.optionalFieldOf("until", 0L).forGetter(s -> s.until),
            Codec.DOUBLE.optionalFieldOf("held", 0.0).forGetter(s -> s.held)
    ).apply(i, (until, held) -> {
        StimulantState s = new StimulantState();
        s.until = until;
        s.held = held;
        return s;
    }));
}
