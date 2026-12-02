package dev.movingcastle.castlelib.physiology;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * The gut infection from raw blood (§9.4.1, part 2c2; body codec key {@code infection}, BODY scope: clears at death,
 * LANE following {@code USER} P2-1). The design's three stamps ({@code inf_onset}, {@code inf_end},
 * {@code inf_immune_until}) plus the bookkeeping the lazy reads need: the drain paid up to, the last cramp read, the bout
 * seed and Rosehip's soothing. All overworld game ticks. Nothing ticks: the due queue wakes at onset and end only.
 */
public final class InfectionState {
    /** Game tick the illness starts; {@link BodyData#UNSET} = not infected. */
    long onset = BodyData.UNSET;
    /** Game tick the illness ends (exclusive); UNSET = not infected. */
    long end = BodyData.UNSET;
    /** No new infection roll before this game tick (3 game days after a recovery or a cure); 0 = none. */
    long immuneUntil;
    /** The diarrhoea drain is paid up to this game tick; UNSET = nothing paid yet (counts from the onset). */
    long paidTo = BodyData.UNSET;
    /** Cramp bouts at or before this game tick are spent (fired, missed or slept through); UNSET = none yet. */
    long crampSeen = BodyData.UNSET;
    /** Seed of the cramp bout times (drawn at the drink). */
    long seed;
    /** Rosehip Syrup soothes the cramps and the fever floor until this game tick; 0 = not soothed. */
    long sootheUntil;

    /** Whether an infection was caught (incubating or ill). */
    boolean infected() {
        return onset != BodyData.UNSET;
    }

    /** Whether the player is ill at {@code game} (onset reached, end not). */
    boolean illAt(long game) {
        return onset != BodyData.UNSET && game >= onset && game < end;
    }

    /** Whether Rosehip soothes the symptoms at {@code game}. */
    boolean soothedAt(long game) {
        return sootheUntil > game;
    }

    /** Ends the course (recovery or a cure): immune for 3 game days from {@code at}. */
    void recover(long at) {
        onset = BodyData.UNSET;
        end = BodyData.UNSET;
        paidTo = BodyData.UNSET;
        crampSeen = BodyData.UNSET;
        sootheUntil = 0;
        immuneUntil = Math.max(immuneUntil, at + PhysiologyTuning.INFECTION_IMMUNE_GAME_TICKS);
    }

    void copyFrom(InfectionState o) {
        onset = o.onset;
        end = o.end;
        immuneUntil = o.immuneUntil;
        paidTo = o.paidTo;
        crampSeen = o.crampSeen;
        seed = o.seed;
        sootheUntil = o.sootheUntil;
    }

    static final Codec<InfectionState> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.LONG.optionalFieldOf("inf_onset", BodyData.UNSET).forGetter(s -> s.onset),
            Codec.LONG.optionalFieldOf("inf_end", BodyData.UNSET).forGetter(s -> s.end),
            Codec.LONG.optionalFieldOf("inf_immune_until", 0L).forGetter(s -> s.immuneUntil),
            Codec.LONG.optionalFieldOf("paid_to", BodyData.UNSET).forGetter(s -> s.paidTo),
            Codec.LONG.optionalFieldOf("cramp_seen", BodyData.UNSET).forGetter(s -> s.crampSeen),
            Codec.LONG.optionalFieldOf("seed", 0L).forGetter(s -> s.seed),
            Codec.LONG.optionalFieldOf("soothe_until", 0L).forGetter(s -> s.sootheUntil)
    ).apply(i, (onset, end, immune, paid, cramp, seed, soothe) -> {
        InfectionState s = new InfectionState();
        s.onset = onset;
        s.end = end;
        s.immuneUntil = immune;
        s.paidTo = paid;
        s.crampSeen = cramp;
        s.seed = seed;
        s.sootheUntil = soothe;
        return s;
    }));
}
