package dev.movingcastle.castlelib.physiology;

/**
 * The body brought to now (immutable; {@link Body#read}). {@code eff} is the effective reserve of §3.2 rule 5;
 * {@code crash} whether a crash is running; {@code fightOn} the fight flag; {@code coreSteps} and {@code water} the
 * environment as read; {@code band} the §6.1 byte ({@link BodyBand}).
 */
public record BodyView(double reserve, double adrenaline, double strain, double glycogen, double fatigue, double lees,
                       double mask, double eff, boolean crash, long crashUntil, boolean fightOn, int coreSteps, double water,
                       byte band) {
    /** The neutral view: a fresh, rested body (what every hook sees when physiology is off). */
    public static final BodyView FRESH = new BodyView(1, 0, 0, 1, 0, 0, 1, 1, false, 0, false, 0, 1, (byte) BodyBand.FRESH);
}
