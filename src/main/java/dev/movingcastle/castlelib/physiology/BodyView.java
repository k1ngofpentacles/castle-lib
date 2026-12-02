package dev.movingcastle.castlelib.physiology;

/**
 * The body brought to now (immutable; {@link Body#read}). {@code eff} is the effective reserve of §3.2 rule 5 (with
 * alcohol's analgesic mask, part 2c1); {@code crash} whether a crash is running; {@code fightOn} the fight flag;
 * {@code coreSteps} and {@code water} the environment as read ({@code coreSteps} one band colder while drunk and cold,
 * §9.3); {@code band} the §6.1 byte ({@link BodyBand}); {@code bac} the blood alcohol (g/dL) and {@code hangover} whether
 * a hangover runs (part 2c1; {@code fatigue} already reads the hangover's +0.1); {@code ill} whether the gut infection of
 * §9.4.1 is in its illness (part 2c2; {@code fatigue} already reads the fever's +0.15 unless Rosehip soothes it).
 */
public record BodyView(double reserve, double adrenaline, double strain, double glycogen, double fatigue, double lees,
                       double mask, double eff, boolean crash, long crashUntil, boolean fightOn, int coreSteps, double water,
                       byte band, double bac, boolean hangover, boolean ill) {
    /** The neutral view: a fresh, rested, sober, well body (what every hook sees when physiology is off). */
    public static final BodyView FRESH = new BodyView(1, 0, 0, 1, 0, 0, 1, 1, false, 0, false, 0, 1, (byte) BodyBand.FRESH,
            0, false, false);
}
