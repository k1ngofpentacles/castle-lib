package dev.movingcastle.castlelib.physiology.restore;

/**
 * One verb of a restorative row (§7.2; build note "Restoratives"). None touches health (§7.2 rule 4): there is no such
 * verb, and an unknown verb skips its row. Efficacy (0..1; a brew's {@code share x (1 - lees)}, 1 for an item or effect row)
 * scales the magnitude of the restoring verbs, never their length; the costs ({@code lees_load}, {@code fatigue}) are paid
 * in full.
 */
public sealed interface RestoreVerb {
    /**
     * {@code timed {stat, multiplier, ticks}}: a timed body-modifier source (step 3, scope body) holding the row
     * {@code {stat, full: multiplier}} at degree = efficacy, so the stat reads ×{@code 1 + (multiplier - 1) x efficacy} for
     * ticks, under the stat's one ceiling with every other source. {@code stat} is a {@code castlelib:body_stat} id (a bare
     * path means {@code castlelib:}).
     */
    record Timed(net.minecraft.resources.ResourceLocation stat, double multiplier, long ticks) implements RestoreVerb {
    }

    /** What {@code refill} fills. */
    enum Pool {
        RESERVE, GLYCOGEN
    }

    /** {@code refill {what, amount}}: reserve (to its cap) or glycogen (to 1) + amount x efficacy. */
    record Refill(Pool what, double amount) implements RestoreVerb {
    }

    /**
     * {@code crash {scale}} or {@code crash {end: true}}: a running crash's remaining time x {@code 1 - (1 - scale) x
     * efficacy} ({@code end} is scale 0). No crash running: nothing.
     */
    record Crash(double scale, boolean end) implements RestoreVerb {
    }

    /** {@code clear_tremor}: the crash's tremor ends (its penalties stay; §7.2 alchemy row). */
    record ClearTremor() implements RestoreVerb {
    }

    /** {@code borrow {ticks, return_scale}}: efficacy of the fatigue is hidden for ticks, then returned x return_scale. */
    record Borrow(long ticks, double returnScale) implements RestoreVerb {
    }

    /** {@code lees_load {amount}}: the Lees + amount (cap 1), in full. */
    record LeesLoad(double amount) implements RestoreVerb {
    }

    /** {@code fatigue {amount}}: fatigue + amount (cap 1), in full. */
    record Fatigue(double amount) implements RestoreVerb {
    }

    /**
     * {@code soothe_infection {days}} (part 2c2, §9.4.1 table): while the gut infection is in its illness, its cramp bouts
     * and its fever floor stop for {@code days} game days (the drain and the slower refill stay; the course is unchanged).
     * Nothing while well. Length, not magnitude: efficacy only gates it (above 0).
     */
    record SootheInfection(double days) implements RestoreVerb {
    }
}
