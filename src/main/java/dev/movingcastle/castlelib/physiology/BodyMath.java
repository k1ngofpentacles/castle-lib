package dev.movingcastle.castlelib.physiology;

import static dev.movingcastle.castlelib.physiology.PhysiologyTuning.*;

/**
 * The closed-form curves of the body (design §3.4: values are computed when read from a stamp, nothing ticks). Pure maths on
 * primitives, no world: the pack tests call these directly.
 */
public final class BodyMath {
    private BodyMath() {
    }

    /** {@code v0 x 2^(-dt / half)}; dt at or under 0 returns v0. */
    public static double decay(double v0, double dt, double half) {
        if (dt <= 0 || half <= 0) {
            return v0;
        }
        return v0 * Math.pow(2.0, -dt / half);
    }

    /** Saturating refill toward {@code cap} with half-time {@code half}: {@code cap - (cap - r0) x 2^(-dt / half)}; over the cap drops to it. */
    public static double refill(double r0, double cap, double dt, double half) {
        if (r0 >= cap) {
            return cap;
        }
        if (dt <= 0) {
            return r0;
        }
        return cap - (cap - r0) * Math.pow(2.0, -dt / half);
    }

    /** Ticks a refill from {@code r0} needs to reach {@code target}, or -1 when it never does (target at or over the cap). */
    public static double refillTicksTo(double r0, double target, double cap, double half) {
        if (r0 >= target) {
            return 0;
        }
        if (target >= cap) {
            return -1;
        }
        return half * (Math.log((cap - r0) / (cap - target)) / Math.log(2.0));
    }

    /** The reserve cap from glycogen and fatigue (§3.2 rule 3: a tired, hungry body has a smaller tank). */
    public static double cap(double glycogen, double fatigue) {
        double g = CAP_GLYCOGEN_FLOOR + (1.0 - CAP_GLYCOGEN_FLOOR) * clamp01(glycogen);
        return clamp01(g * (1.0 - CAP_FATIGUE_LOSS * clamp01(fatigue)));
    }

    /** The reserve refill half-time, slowed by strain, heat, low water and fatigue (§3.2 rules 3 and 8). */
    public static double refillHalf(double strain, int coreSteps, double water, double fatigue) {
        double h = RESERVE_HALF_TICKS * (1.0 + REFILL_STRAIN_SLOW * Math.max(0.0, strain));
        if (coreSteps > 0) {
            h *= 1.0 + REFILL_HEAT_SLOW_PER_STEP * coreSteps;
        }
        if (water < LOW_WATER) {
            h *= REFILL_LOW_WATER_SLOW;
        }
        return h * (1.0 + REFILL_FATIGUE_SLOW * clamp01(fatigue));
    }

    /** Effective reserve (§3.2 rule 5): {@code max(reserve, adrenaline x mask)}, the raw reserve in the crash (rule 6). */
    public static double eff(double reserve, double adrenaline, double mask, boolean crash) {
        return crash ? reserve : Math.max(reserve, adrenaline * mask);
    }

    /** Crash length in ticks for {@code maskedTicks} masked (§5.2 rule 7: 30 s + 15 s per full 3 min, at most 3 min). */
    public static long crashLength(long maskedTicks) {
        long steps = Math.max(0L, maskedTicks) / CRASH_STEP_MASKED_TICKS;
        return Math.min(CRASH_MAX_TICKS, CRASH_BASE_TICKS + steps * CRASH_STEP_TICKS);
    }

    /** The tick adrenaline {@code a0} at {@code stamp} falls under {@link PhysiologyTuning#CRASH_THRESHOLD}. */
    public static long crashDue(double a0, long stamp) {
        if (a0 <= CRASH_THRESHOLD) {
            return stamp;
        }
        return stamp + (long) Math.ceil(ADRENALINE_HALF_TICKS * Math.log(a0 / CRASH_THRESHOLD) / Math.log(2.0));
    }

    /** Fatigue after sleeping {@code hours} (§7.2b): clears {@code min(1, hours / 8 x quality)} of itself. */
    public static double sleepFatigue(double fatigue, double hours, double quality) {
        double share = Math.min(1.0, Math.max(0.0, hours) / SLEEP_FULL_HOURS * quality);
        return fatigue * (1.0 - share);
    }

    /**
     * Fatigue after sleeping down to {@code floor} (step 3, the {@code fatigue_floor} stat; horizons §3.1 "sleep clears
     * fatigue only down to the floor"): the part over the floor clears as {@link #sleepFatigue(double, double, double)}; at or
     * under the floor nothing clears. Floor 0 is the plain curve.
     */
    public static double sleepFatigue(double fatigue, double hours, double quality, double floor) {
        if (floor <= 0) {
            return sleepFatigue(fatigue, hours, quality);
        }
        if (fatigue <= floor) {
            return fatigue;
        }
        return floor + sleepFatigue(fatigue - floor, hours, quality);
    }

    /** Lees after sleeping {@code hours} (§7.2b: asleep half-time 12 game hours, times the quality). */
    public static double sleepLees(double lees, double hours, double quality) {
        return decay(lees, Math.max(0.0, hours) * quality, SLEEP_LEES_HALF_HOURS);
    }

    /**
     * Sleep Quality's night score as the asleep-rate multiplier (USER SQ-1, 2026-12-02, options 1 and 3): score at or under
     * 6: {@code 0.5 + 0.5 x max(score, 0) / 6}; over 6: {@code min(score / 6, 1.25)}. Continuous at 6 (= 1.0).
     */
    public static double sleepQualityMultiplier(int score) {
        if (score <= SLEEP_QUALITY_NEUTRAL_SCORE) {
            return SLEEP_QUALITY_FLOOR + (1.0 - SLEEP_QUALITY_FLOOR) * Math.max(score, 0) / SLEEP_QUALITY_NEUTRAL_SCORE;
        }
        return Math.min(score / SLEEP_QUALITY_NEUTRAL_SCORE, SLEEP_BONUS_CAP);
    }

    /**
     * Fatigue gained awake between game ticks {@code from} and {@code to}, awake since {@code awakeSince} (§3.2 rule 7: rises
     * past about 16 game hours awake).
     */
    public static double awakeFatigue(long from, long to, long awakeSince) {
        long onset = awakeSince + FATIGUE_ONSET_GAME_TICKS;
        long start = Math.max(from, onset);
        if (to <= start) {
            return 0.0;
        }
        return (to - start) / 1000.0 * FATIGUE_PER_AWAKE_HOUR;
    }

    /** Glycogen refilled over {@code dGame} game ticks with food share 0..1 (§3.2 rule 7: 5x faster fed than starving). */
    public static double glycogenRefill(double g0, double dGame, double foodShare) {
        if (dGame <= 0) {
            return g0;
        }
        double rate = GLYCOGEN_REFILL_PER_GAME_TICK
                * (GLYCOGEN_STARVING_SHARE + (1.0 - GLYCOGEN_STARVING_SHARE) * clamp01(foodShare));
        return Math.min(1.0, g0 + dGame * rate);
    }

    /** The cold factor on swing and poise (§6.3: 1 - 0.03 per Homeostatic step under LOW); 1 when not cold. */
    public static double coldFactor(int coreSteps) {
        return coreSteps < 0 ? Math.max(0.0, 1.0 + COLD_POWER_PER_STEP * coreSteps) : 1.0;
    }

    // ---- §3.3 and §6.3 multipliers ----

    /** Parry and perfect block window: {@code 0.5 + 0.5 x eff}, narrowest (0.5) in the crash (§3.3). */
    public static double windowScale(double eff, boolean crash) {
        return crash ? 0.5 : 0.5 + 0.5 * clamp01(eff);
    }

    /** Dodge i-frames: {@code 0.4 + 0.6 x eff} (§3.3). */
    public static double iframeScale(double eff) {
        return 0.4 + 0.6 * clamp01(eff);
    }

    /** Skill cooldowns: {@code 1 + 0.5 x (1 - eff)}, ceiling 1.5 (§6.3). */
    public static double cooldownScale(double eff) {
        return 1.0 + 0.5 * (1.0 - clamp01(eff));
    }

    /** Attack speed (strength recharge): {@code 0.7 + 0.3 x eff}, floor 0.7 (§6.3). */
    public static double attackRechargeScale(double eff) {
        return 0.7 + 0.3 * clamp01(eff);
    }

    /** Melee damage dealt: {@code (0.8 + 0.2 x eff) x cold}, floor 0.7 (§6.3). */
    public static double meleeDamageScale(double eff, int coreSteps) {
        return Math.max(0.7, (0.8 + 0.2 * clamp01(eff)) * coldFactor(coreSteps));
    }

    /** Ranged draw and charge time: {@code 1 + 0.3 x (1 - eff)}, ceiling 1.3 (§6.3). */
    public static double drawTimeScale(double eff) {
        return Math.min(1.3, 1.0 + 0.3 * (1.0 - clamp01(eff)));
    }

    /** Player poise max multiplier: scales with glycogen, times the cold factor (§3.3, §3.2 rule 8). */
    public static double poiseMaxScale(double glycogen, int coreSteps) {
        return (POISE_GLYCOGEN_FLOOR + (1.0 - POISE_GLYCOGEN_FLOOR) * clamp01(glycogen)) * coldFactor(coreSteps);
    }

    /** Player poise regain multiplier: with reserve (§3.3). */
    public static double poiseRegainScale(double eff) {
        return POISE_REGAIN_FLOOR + (1.0 - POISE_REGAIN_FLOOR) * clamp01(eff);
    }

    static double clamp01(double v) {
        return v < 0 ? 0 : (v > 1 ? 1 : v);
    }
}
