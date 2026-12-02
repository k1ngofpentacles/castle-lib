package dev.movingcastle.castlelib.physiology;

import java.util.ArrayList;
import java.util.List;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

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
    /** Part 2b: the last surge stamps (0.6^n ring). */
    final List<Long> surges = new ArrayList<>();
    /** Part 2b: the masked-time log (12 in 40 min ceiling). */
    final List<Long> maskLog = new ArrayList<>();

    /** Not saved: the last band byte sent, -1 = none yet. */
    int lastBand = -1;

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

    public static final Codec<BodyData> CODEC = RecordCodecBuilder.create(i -> i.group(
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
            Codec.LONG.listOf().optionalFieldOf("surges", List.of()).forGetter(d -> List.copyOf(d.surges)),
            Codec.LONG.listOf().optionalFieldOf("mask_log", List.of()).forGetter(d -> List.copyOf(d.maskLog))
    ).apply(i, (reserve, adrenaline, strain, glycogen, fatigue, lees, stampReal, stampGame, crashUntil, combatUntil,
                bedDayTime, awakeSince, sprintCm, episode, surges, maskLog) -> {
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
        d.surges.addAll(surges);
        d.maskLog.addAll(maskLog);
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
        for (String field : SOUL_FIELDS) {
            switch (field) {
                case "strain" -> d.strain = old.strain;
                case "fatigue" -> d.fatigue = old.fatigue;
                case "crash_until" -> d.crashUntil = old.crashUntil;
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
        lastBand = -1;
    }
}
