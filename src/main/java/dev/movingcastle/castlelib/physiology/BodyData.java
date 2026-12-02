package dev.movingcastle.castlelib.physiology;

import java.util.ArrayList;
import java.util.List;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import com.mojang.serialization.MapCodec;

import dev.movingcastle.castlelib.physiology.modifier.ModifierStore;
import net.minecraft.core.BlockPos;

/**
 * The saved body of a player (attachment {@code castlelib:body}; build note "State"). Mutable, server thread only. Values
 * are as of the stamps; {@link Body} brings them to now. Real-time stamps are server ticks, game stamps the overworld game
 * clock. {@code lees} (part 2d) and the re-spike ring {@code surges}/{@code mask_log} (part 2b) are in the format already,
 * unused here.
 */
public final class BodyData {
    /**
     * The soul fields: copied through death (horizons §5); every other field resets to the new body's default
     * ({@code USER} 2026-12-02, P2-1 option 2: the body holds the Lees; P2-2 option 1: full glycogen).
     */
    public static final List<String> SOUL_FIELDS = List.of("strain", "fatigue", "crash_until");
    /** A stamp never set (server ticks restart at 0 and tests date stamps back, so negative ticks are valid). */
    public static final long UNSET = Long.MIN_VALUE;

    double reserve = 1.0;
    double adrenaline = 0.0;
    double strain = 0.0;
    double glycogen = 1.0;
    double fatigue = 0.0;
    double lees = 0.0;
    /** Server tick the real-time values are as of; UNSET = never read (set at the first read). */
    long stampReal = UNSET;
    /** Game tick the game-clock values are as of; UNSET = never read. */
    long stampGame = UNSET;
    /** Server tick the crash ends; 0 = no crash pending its end. */
    long crashUntil = 0;
    /** Server tick the fight flag lapses (part 2b replaces this with the threat set). */
    long combatUntil = 0;
    /** Overworld day time at bed, -1 = not in bed (§7.2b). */
    long bedDayTime = -1;
    /** Game tick the player last woke (or was first seen); UNSET = unset. */
    long awakeSince = UNSET;
    /** The sprint statistic (cm) at the last charge, -1 = not tracking (no fight). */
    long sprintCm = -1;
    /** The surge episode (one fight's masked work, landed by the crash). */
    final Episode episode = new Episode();
    /** Part 2b: the last surge stamps (0.6^n ring, at most {@link PhysiologyTuning#RESPIKE_RING}). */
    final List<Long> surges = new ArrayList<>();
    /**
     * Part 2b: closed masked intervals, flat {@code [start, end, start, end, ...]} (12 in 40 min ceiling). The running
     * interval is not stored: it runs from {@code max(episode.start, maskOffUntil)} while the episode is armed and the mask
     * is not off.
     */
    final List<Long> maskLog = new ArrayList<>();
    /** Part 2b: stamps of the re-spike gains in {@link #gains} (rolling 0.6 per 10 min). */
    final List<Long> gainTicks = new ArrayList<>();
    /** Part 2b: adrenaline gained by each re-spike, beside {@link #gainTicks}. */
    final List<Double> gains = new ArrayList<>();
    /** Part 2b: the mask ceiling holds the mask at 0 until this server tick; UNSET = never tripped (ticks may be negative). */
    long maskOffUntil = UNSET;
    /**
     * Part 2d: server tick the crash's tremor ends (the band byte's {@link BodyBand#TREMOR} flag); 0 = none. Set to the
     * crash end when a crash lands; {@code clear_tremor} zeroes it. Copies through death with {@code crash_until}.
     */
    long tremorUntil = 0;
    /** Part 2d: fatigue a {@code borrow} hid, already x its return scale; returns at {@link #borrowUntil}. A soul debt. */
    double borrowDebt = 0.0;
    /** Part 2d: server tick the borrowed fatigue returns. */
    long borrowUntil = 0;
    /**
     * Step 3: the body-modifier sources (codec key {@code modifiers}); part 2d's {@code timed} restoratives are timed BODY
     * sources here. Soul sources copy through death, body sources reset.
     */
    final ModifierStore modifiers = new ModifierStore();
    /** Step 3: overworld game tick this body was born (first join, each respawn); UNSET = never stamped. */
    long bodyBorn = UNSET;
    /** Part 2c1: the alcohol curve and the hangover (codec key {@code alcohol}; BODY scope, reset at death). */
    final AlcoholState alcohol = new AlcoholState();
    /** Part 2c2: swallowed blood (codec key {@code blood}; BODY scope, reset at death). */
    final BloodState blood = new BloodState();
    /** Part 2c2: the gut infection and its immunity (codec key {@code infection}; BODY scope, reset at death). */
    final InfectionState infection = new InfectionState();
    /** Part 2c3: the stimulant fatigue mask (codec key {@code stimulant}; BODY scope, reset at death). */
    final StimulantState stimulant = new StimulantState();

    /** Not saved: the last band byte sent, -1 = none yet. */
    int lastBand = -1;
    /** Not saved: the last consumption band byte sent (part 2c1), -1 = none yet. */
    int lastConsume = -1;
    /** Not saved: the game tick the last sent consumption band was expected to end, -1 = unknown. */
    long lastConsumeUntil = -1;
    /** Not saved: the bed position written at bed (Sleep Quality reads it at waking), null = none. */
    BlockPos bedPos;

    /** One surge episode: armed while {@code start != UNSET}. */
    static final class Episode {
        long start = UNSET;
        double work;
        double strain;
        int surges;

        boolean armed() {
            return start != UNSET;
        }

        void clear() {
            start = UNSET;
            work = 0;
            strain = 0;
            surges = 0;
        }

        static final Codec<Episode> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.optionalFieldOf("start", UNSET).forGetter(e -> e.start),
                Codec.DOUBLE.optionalFieldOf("work", 0.0).forGetter(e -> e.work),
                Codec.DOUBLE.optionalFieldOf("strain", 0.0).forGetter(e -> e.strain),
                Codec.INT.optionalFieldOf("surges", 0).forGetter(e -> e.surges)
        ).apply(i, (s, w, st, n) -> {
            Episode e = new Episode();
            e.start = s;
            e.work = w;
            e.strain = st;
            e.surges = n;
            return e;
        }));
    }

    /** The re-spike state (part 2b), nested: the body codec is at the 16-field limit of a record codec. */
    record Respike(List<Long> surges, List<Long> maskLog, List<Long> gainTicks, List<Double> gains, long maskOffUntil) {
        static Respike of(BodyData d) {
            return new Respike(List.copyOf(d.surges), List.copyOf(d.maskLog), List.copyOf(d.gainTicks),
                    List.copyOf(d.gains), d.maskOffUntil);
        }

        static final Respike EMPTY = new Respike(List.of(), List.of(), List.of(), List.of(), UNSET);

        static final Codec<Respike> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.listOf().optionalFieldOf("surges", List.of()).forGetter(Respike::surges),
                Codec.LONG.listOf().optionalFieldOf("mask_log", List.of()).forGetter(Respike::maskLog),
                Codec.LONG.listOf().optionalFieldOf("gain_ticks", List.of()).forGetter(Respike::gainTicks),
                Codec.DOUBLE.listOf().optionalFieldOf("gains", List.of()).forGetter(Respike::gains),
                Codec.LONG.optionalFieldOf("mask_off_until", UNSET).forGetter(Respike::maskOffUntil)
        ).apply(i, Respike::new));
    }

    /** The restorative state (part 2d), nested for the same 16-field limit. */
    record Restore(long tremorUntil, double borrowDebt, long borrowUntil) {
        static Restore of(BodyData d) {
            return new Restore(d.tremorUntil, d.borrowDebt, d.borrowUntil);
        }

        static final Restore EMPTY = new Restore(0L, 0.0, 0L);

        static final Codec<Restore> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.optionalFieldOf("tremor_until", 0L).forGetter(Restore::tremorUntil),
                Codec.DOUBLE.optionalFieldOf("borrow_debt", 0.0).forGetter(Restore::borrowDebt),
                Codec.LONG.optionalFieldOf("borrow_until", 0L).forGetter(Restore::borrowUntil)
        ).apply(i, Restore::new));
    }

    /** The 16 core fields (a record codec's limit) as one map codec; {@link #CODEC} adds step 3's keys beside them. */
    private static final MapCodec<BodyData> CORE = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.DOUBLE.optionalFieldOf("reserve", 1.0).forGetter(d -> d.reserve),
            Codec.DOUBLE.optionalFieldOf("adrenaline", 0.0).forGetter(d -> d.adrenaline),
            Codec.DOUBLE.optionalFieldOf("strain", 0.0).forGetter(d -> d.strain),
            Codec.DOUBLE.optionalFieldOf("glycogen", 1.0).forGetter(d -> d.glycogen),
            Codec.DOUBLE.optionalFieldOf("fatigue", 0.0).forGetter(d -> d.fatigue),
            Codec.DOUBLE.optionalFieldOf("lees", 0.0).forGetter(d -> d.lees),
            Codec.LONG.optionalFieldOf("stamp_real", UNSET).forGetter(d -> d.stampReal),
            Codec.LONG.optionalFieldOf("stamp_game", UNSET).forGetter(d -> d.stampGame),
            Codec.LONG.optionalFieldOf("crash_until", 0L).forGetter(d -> d.crashUntil),
            Codec.LONG.optionalFieldOf("combat_until", 0L).forGetter(d -> d.combatUntil),
            Codec.LONG.optionalFieldOf("bed_day_time", -1L).forGetter(d -> d.bedDayTime),
            Codec.LONG.optionalFieldOf("awake_since", UNSET).forGetter(d -> d.awakeSince),
            Codec.LONG.optionalFieldOf("sprint_cm", -1L).forGetter(d -> d.sprintCm),
            Episode.CODEC.optionalFieldOf("episode", new Episode()).forGetter(d -> d.episode),
            Respike.CODEC.optionalFieldOf("respike", Respike.EMPTY).forGetter(Respike::of),
            Restore.CODEC.lenientOptionalFieldOf("restore", Restore.EMPTY).forGetter(Restore::of)
    ).apply(i, (reserve, adrenaline, strain, glycogen, fatigue, lees, stampReal, stampGame, crashUntil, combatUntil,
                bedDayTime, awakeSince, sprintCm, episode, respike, restore) -> {
        BodyData d = new BodyData();
        d.reserve = reserve;
        d.adrenaline = adrenaline;
        d.strain = strain;
        d.glycogen = glycogen;
        d.fatigue = fatigue;
        d.lees = lees;
        d.stampReal = stampReal;
        d.stampGame = stampGame;
        d.crashUntil = crashUntil;
        d.combatUntil = combatUntil;
        d.bedDayTime = bedDayTime;
        d.awakeSince = awakeSince;
        d.sprintCm = sprintCm;
        d.episode.start = episode.start;
        d.episode.work = episode.work;
        d.episode.strain = episode.strain;
        d.episode.surges = episode.surges;
        d.surges.addAll(respike.surges());
        d.maskLog.addAll(respike.maskLog());
        d.gainTicks.addAll(respike.gainTicks());
        d.gains.addAll(respike.gains());
        d.maskOffUntil = respike.maskOffUntil();
        d.tremorUntil = restore.tremorUntil();
        d.borrowDebt = restore.borrowDebt();
        d.borrowUntil = restore.borrowUntil();
        return d;
    }));

    /** The body codec: {@link #CORE} plus step 3's {@code modifiers} and {@code body_born} at the top level. */
    public static final Codec<BodyData> CODEC = RecordCodecBuilder.create(i -> i.group(
            CORE.forGetter(d -> d),
            ModifierStore.CODEC.lenientOptionalFieldOf("modifiers", new ModifierStore()).forGetter(d -> d.modifiers),
            Codec.LONG.optionalFieldOf("body_born", UNSET).forGetter(d -> d.bodyBorn),
            AlcoholState.CODEC.lenientOptionalFieldOf("alcohol", new AlcoholState()).forGetter(d -> d.alcohol),
            BloodState.CODEC.lenientOptionalFieldOf("blood", new BloodState()).forGetter(d -> d.blood),
            InfectionState.CODEC.lenientOptionalFieldOf("infection", new InfectionState()).forGetter(d -> d.infection),
            StimulantState.CODEC.lenientOptionalFieldOf("stimulant", new StimulantState()).forGetter(d -> d.stimulant)
    ).apply(i, (d, modifiers, born, alcohol, blood, infection, stimulant) -> {
        d.modifiers.copyFrom(modifiers);
        d.bodyBorn = born;
        d.alcohol.copyFrom(alcohol);
        d.blood.copyFrom(blood);
        d.infection.copyFrom(infection);
        d.stimulant.copyFrom(stimulant);
        return d;
    }));

    /**
     * The body after a death: a fresh body (reserve 1, adrenaline 0, glycogen 1, lees 0, no fight, no episode) that keeps
     * the {@link #SOUL_FIELDS} of {@code old}. Stamps carry over so the soul values keep decaying from where they were.
     */
    public static BodyData afterDeath(BodyData old) {
        BodyData d = new BodyData();
        d.stampReal = old.stampReal;
        d.stampGame = old.stampGame;
        d.awakeSince = old.awakeSince;
        // step 3: soul-scoped modifier sources copy through death, body-scoped (and timed) ones reset
        d.modifiers.copySoulFrom(old.modifiers);
        d.bodyBorn = old.bodyBorn;
        for (String field : SOUL_FIELDS) {
            switch (field) {
                case "strain" -> d.strain = old.strain;
                case "fatigue" -> {
                    // borrowed fatigue is fatigue: a new body does not shed the debt
                    d.fatigue = old.fatigue;
                    d.borrowDebt = old.borrowDebt;
                    d.borrowUntil = old.borrowUntil;
                }
                case "crash_until" -> {
                    d.crashUntil = old.crashUntil;
                    d.tremorUntil = old.tremorUntil;
                }
                default -> throw new IllegalStateException("unknown soul field " + field);
            }
        }
        return d;
    }

    /** Copies every saved field of {@code from} into this (the attachment holds one instance). */
    void copyFrom(BodyData from) {
        reserve = from.reserve;
        adrenaline = from.adrenaline;
        strain = from.strain;
        glycogen = from.glycogen;
        fatigue = from.fatigue;
        lees = from.lees;
        stampReal = from.stampReal;
        stampGame = from.stampGame;
        crashUntil = from.crashUntil;
        combatUntil = from.combatUntil;
        bedDayTime = from.bedDayTime;
        awakeSince = from.awakeSince;
        sprintCm = from.sprintCm;
        episode.start = from.episode.start;
        episode.work = from.episode.work;
        episode.strain = from.episode.strain;
        episode.surges = from.episode.surges;
        surges.clear();
        surges.addAll(from.surges);
        maskLog.clear();
        maskLog.addAll(from.maskLog);
        gainTicks.clear();
        gainTicks.addAll(from.gainTicks);
        gains.clear();
        gains.addAll(from.gains);
        maskOffUntil = from.maskOffUntil;
        tremorUntil = from.tremorUntil;
        borrowDebt = from.borrowDebt;
        borrowUntil = from.borrowUntil;
        modifiers.copyFrom(from.modifiers);
        bodyBorn = from.bodyBorn;
        alcohol.copyFrom(from.alcohol);
        blood.copyFrom(from.blood);
        infection.copyFrom(from.infection);
        stimulant.copyFrom(from.stimulant);
        lastBand = -1;
        lastConsume = -1;
        lastConsumeUntil = -1;
        bedPos = null;
    }
}
