package dev.movingcastle.castlelib.physiology;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * The alcohol state of the body (§9.3, part 2c1; body codec key {@code alcohol}). One closed-form curve from
 * {@code ethStamp}: {@code bac0} g/dL then, {@code gutEthG} grams not yet absorbed with half-time {@code absHalf} game
 * ticks. Game clock. BODY scope: a new body after a death starts sober (a fresh {@code BodyData}).
 */
public final class AlcoholState {
    /** Grams swallowed and not yet absorbed, as of {@link #ethStamp}. */
    double gutEthG;
    /** BAC (g/dL) at {@link #ethStamp}. */
    double bac0;
    /** Overworld game tick the curve starts; {@link BodyData#UNSET} = sober. */
    long ethStamp = BodyData.UNSET;
    /** The highest BAC this drinking episode reached up to {@link #ethStamp} (the curve's own peak is added when read). */
    double bacPeak;
    /** Game tick the hangover ends; 0 = none. */
    long hangoverUntil;
    /** The hangover's size, its length as a share of a game day (peak / 0.15, at most 1); 0 = none. */
    double hangoverSize;
    /** Absorption half-time of the gut, game ticks (set at each drink: doubled when fed). */
    double absHalf = PhysiologyTuning.ALCOHOL_ABS_HALF_GAME_TICKS;
    /** BAC at the start of the current rise window (vomiting needs a rise of 0.10 inside a game hour). */
    double riseFrom;
    /** Game tick the rise window opened; UNSET = none. */
    long riseStamp = BodyData.UNSET;

    /** Whether a curve runs (ethanol in the gut or in the blood). */
    boolean active() {
        return ethStamp != BodyData.UNSET && (gutEthG > 1e-9 || bac0 > 0);
    }

    /** Ends the drinking episode (the hangover stays). */
    void sober() {
        gutEthG = 0;
        bac0 = 0;
        ethStamp = BodyData.UNSET;
        bacPeak = 0;
        absHalf = PhysiologyTuning.ALCOHOL_ABS_HALF_GAME_TICKS;
        riseFrom = 0;
        riseStamp = BodyData.UNSET;
    }

    void copyFrom(AlcoholState o) {
        gutEthG = o.gutEthG;
        bac0 = o.bac0;
        ethStamp = o.ethStamp;
        bacPeak = o.bacPeak;
        hangoverUntil = o.hangoverUntil;
        hangoverSize = o.hangoverSize;
        absHalf = o.absHalf;
        riseFrom = o.riseFrom;
        riseStamp = o.riseStamp;
    }

    static final Codec<AlcoholState> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.DOUBLE.optionalFieldOf("gut_eth_g", 0.0).forGetter(a -> a.gutEthG),
            Codec.DOUBLE.optionalFieldOf("bac0", 0.0).forGetter(a -> a.bac0),
            Codec.LONG.optionalFieldOf("eth_stamp", BodyData.UNSET).forGetter(a -> a.ethStamp),
            Codec.DOUBLE.optionalFieldOf("bac_peak", 0.0).forGetter(a -> a.bacPeak),
            Codec.LONG.optionalFieldOf("hangover_until", 0L).forGetter(a -> a.hangoverUntil),
            Codec.DOUBLE.optionalFieldOf("hangover_size", 0.0).forGetter(a -> a.hangoverSize),
            Codec.DOUBLE.optionalFieldOf("abs_half", PhysiologyTuning.ALCOHOL_ABS_HALF_GAME_TICKS).forGetter(a -> a.absHalf),
            Codec.DOUBLE.optionalFieldOf("rise_from", 0.0).forGetter(a -> a.riseFrom),
            Codec.LONG.optionalFieldOf("rise_stamp", BodyData.UNSET).forGetter(a -> a.riseStamp)
    ).apply(i, (gut, bac0, stamp, peak, hUntil, hSize, half, riseFrom, riseStamp) -> {
        AlcoholState a = new AlcoholState();
        a.gutEthG = gut;
        a.bac0 = bac0;
        a.ethStamp = stamp;
        a.bacPeak = peak;
        a.hangoverUntil = hUntil;
        a.hangoverSize = hSize;
        a.absHalf = half > 0 ? half : PhysiologyTuning.ALCOHOL_ABS_HALF_GAME_TICKS;
        a.riseFrom = riseFrom;
        a.riseStamp = riseStamp;
        return a;
    }));
}
