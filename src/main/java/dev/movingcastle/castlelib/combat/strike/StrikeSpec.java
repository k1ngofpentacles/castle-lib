package dev.movingcastle.castlelib.combat.strike;

/**
 * What one weapon's strike needs, computed once per data load (lq-344 S2; design 15.2, 15.4).
 *
 * @param windup      W, the wind-up length in ticks (1..31)
 * @param delivery    D, the last ticks of the wind-up during which only a hold of 9 or more interrupts
 * @param hold        the shortest stun that interrupts the loading strike; {@link #NO_HOLD} on the client (not synced)
 * @param trackDeg    the steer limit in degrees
 * @param smashWindup wind-up of a falling smash (0: none); {@link #NO_SMASH} where the moveset names none
 * @param override    a moveset override (windup_ticks or windup_delivery) decided W or D, not the rule
 * @param smashTier   the moveset names a smash tier: with {@code MaceItem.canSmashAttack} a click is a smash (HitTiers.smashes; synced so
 *                    the attacker's client reads a smash as the server does, S3b review)
 * @param critWindup  wind-up of a crit click (0..31; lq-398): 0 is instant (vanilla attacks at the click, so the crit lands); a non-zero
 *                    value queues the crit like any blow, so it lands after touch-down and vanilla will not crit it
 */
public record StrikeSpec(int windup, int delivery, int hold, double trackDeg, int smashWindup, boolean override, boolean smashTier,
                         int critWindup) {
    /**
     * Crit wind-up where the moveset names none. PROVISIONAL(jump-crit-windup): "almost no windup" (user, docs/showcase/decisions.md:768)
     * read as 0; non-zero values only from the combat designer's cards.
     */
    public static final int DEFAULT_CRIT_WINDUP = 0;

    /** The hold of a spec read on the client: the server alone uses it. */
    public static final int NO_HOLD = -1;
    /** No smash wind-up named: a smash winds up like any blow. */
    public static final int NO_SMASH = -1;
}
