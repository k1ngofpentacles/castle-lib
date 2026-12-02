package dev.movingcastle.castlelib.physiology;

/**
 * Every physiology number in one place (design: docs/design/castle-lib-physiology.md, build note
 * docs/design/castle-lib-physiology-build.md). Each is {@code PROVISIONAL(physiology-<name>)}: the design's value where it
 * gives one (cited), else a lane pick to be tuned. Times are in ticks: "real" ticks are server ticks
 * ({@code MinecraftServer.getTickCount()}), "game" ticks are the overworld game clock; 20 ticks a second, 1000 game ticks a
 * game hour.
 */
public final class PhysiologyTuning {
    private PhysiologyTuning() {
    }

    // ---- reserve (§3.2 rule 3, fact sheet pcr_half_time_calf 34-42 s) ----
    /** PROVISIONAL(physiology-reserve-half): refill half-time, real ticks (35 s, §3.2 rule 3). */
    public static final double RESERVE_HALF_TICKS = 35 * 20;
    /** PROVISIONAL(physiology-reserve-strain-slow): half-time x (1 + this x strain) (§3.2 rule 3 "slowed by strain"; lane pick). */
    public static final double REFILL_STRAIN_SLOW = 0.5;
    /** PROVISIONAL(physiology-reserve-heat-slow): half-time x (1 + this x hot steps) (§3.2 rule 8; lane pick). */
    public static final double REFILL_HEAT_SLOW_PER_STEP = 0.25;
    /** PROVISIONAL(physiology-reserve-water-slow): half-time x this while water is low (§3.2 rule 3; lane pick). */
    public static final double REFILL_LOW_WATER_SLOW = 1.25;
    /** PROVISIONAL(physiology-reserve-fatigue-slow): half-time x (1 + this x fatigue) (§3.2 rule 3; lane pick). */
    public static final double REFILL_FATIGUE_SLOW = 1.0;
    /** PROVISIONAL(physiology-cap-glycogen): cap = this + (1 - this) x glycogen (§3.2 rule 3 "capped by glycogen"; lane pick). */
    public static final double CAP_GLYCOGEN_FLOOR = 0.4;
    /** PROVISIONAL(physiology-cap-fatigue): cap x (1 - this x fatigue) (§3.2 rule 3 "capped by fatigue"; lane pick). */
    public static final double CAP_FATIGUE_LOSS = 0.5;

    // ---- effort (§3.2 rule 2, §3.5; brief 2a item 3) ----
    /** PROVISIONAL(physiology-cost-swing): a swing with no moveset cost and no tier (brief 2a: 0.06). */
    public static final double COST_SWING = 0.06;
    /** PROVISIONAL(physiology-cost-swing-light): tier {@code light} default (lane pick). */
    public static final double COST_SWING_LIGHT = 0.045;
    /** PROVISIONAL(physiology-cost-swing-heavy): tier {@code heavy} default (lane pick). */
    public static final double COST_SWING_HEAVY = 0.08;
    /** PROVISIONAL(physiology-cost-swing-break): tier {@code break} default (lane pick). */
    public static final double COST_SWING_BREAK = 0.10;
    /** PROVISIONAL(physiology-cost-swing-tick): tier {@code tick} default (lane pick). */
    public static final double COST_SWING_TICK = 0.02;
    /** PROVISIONAL(physiology-cost-dodge): a dodge (brief 2a: 0.10). */
    public static final double COST_DODGE = 0.10;
    /** PROVISIONAL(physiology-cost-block): a shield block, perfect or not (brief 2a: 0.05). */
    public static final double COST_BLOCK = 0.05;
    /** PROVISIONAL(physiology-cost-sprint): per block sprinted while the fight is on (lane pick: about 0.02 a second). */
    public static final double COST_SPRINT_PER_BLOCK = 0.004;
    /** PROVISIONAL(physiology-cost-low-water): effort cost x this while water is low (§3.2 rule 8; lane pick). */
    public static final double COST_LOW_WATER = 1.25;
    /** PROVISIONAL(physiology-low-water): water (0..1) under this is "low" (§3.2 rule 8: about a quarter). */
    public static final double LOW_WATER = 0.25;
    /** PROVISIONAL(physiology-fight-length): the fight flag lasts this long after a hit taken or dealt (brief 2a: 20 s). */
    public static final long FIGHT_TICKS = 20 * 20;

    // ---- adrenaline and the crash (§3.2 rules 4-6, §5.2 rule 7) ----
    /** PROVISIONAL(physiology-epi-half): adrenaline half-life, real ticks (fact sheet epi_half_life 3.5 min). */
    public static final double ADRENALINE_HALF_TICKS = 3.5 * 60 * 20;
    /** PROVISIONAL(physiology-crash-threshold): the crash lands when adrenaline falls under this after a surge (lane pick). */
    public static final double CRASH_THRESHOLD = 0.2;
    /** PROVISIONAL(physiology-crash-base): crash length base (§5.2 rule 7: 30 s). */
    public static final long CRASH_BASE_TICKS = 30 * 20;
    /** PROVISIONAL(physiology-crash-step): added per full {@link #CRASH_STEP_MASKED_TICKS} masked (§5.2 rule 7: 15 s). */
    public static final long CRASH_STEP_TICKS = 15 * 20;
    /** PROVISIONAL(physiology-crash-step-masked): the masked time per step (§5.2 rule 7: 3 min). */
    public static final long CRASH_STEP_MASKED_TICKS = 3 * 60 * 20;
    /** PROVISIONAL(physiology-crash-max): crash length ceiling (§5.2 rule 7: 3 min). */
    public static final long CRASH_MAX_TICKS = 3 * 60 * 20;
    /** PROVISIONAL(physiology-crash-food): vanilla food exhaustion per unit of the fight's strain (lane pick; 4 = one food point). */
    public static final double FOOD_EXHAUSTION_PER_STRAIN = 4.0;
    /** PROVISIONAL(physiology-crash-water): water exhaustion per unit of the fight's strain (lane pick). */
    public static final double WATER_EXHAUSTION_PER_STRAIN = 4.0;
    /** PROVISIONAL(physiology-crash-water-heat): water share x (1 + this x hot steps) (§3.2 rule 6 "heat raises the share"). */
    public static final double WATER_HEAT_PER_STEP = 0.5;
    /** PROVISIONAL(physiology-crash-glycogen): glycogen lost per unit of the fight's work (reserve + strain spent; lane pick). */
    public static final double GLYCOGEN_PER_WORK = 0.05;
    /** PROVISIONAL(physiology-crash-fatigue-surge): fatigue added per surge of the fight, at the crash (lane pick). */
    public static final double FATIGUE_PER_SURGE = 0.02;
    /** PROVISIONAL(physiology-crash-fatigue-long): fatigue added per masked minute, at the crash (the cortisol tail; lane pick). */
    public static final double FATIGUE_PER_MASKED_MINUTE = 0.005;

    // ---- strain (§3.2 rule 6, fact sheet lactate_half_time_passive 21.5 min) ----
    /** PROVISIONAL(physiology-strain-half): strain clearance half-time, real ticks (passive 21.5 min; active recovery not read). */
    public static final double STRAIN_HALF_TICKS = 21.5 * 60 * 20;

    // ---- the slow state, game clock (§3.2 rule 7) ----
    /** PROVISIONAL(physiology-glycogen-refill): full refill in one game day while well fed (fact sheet glycogen_full_replenish). */
    public static final double GLYCOGEN_REFILL_PER_GAME_TICK = 1.0 / 24000.0;
    /** PROVISIONAL(physiology-glycogen-starving): refill share while starving (fact sheet: 1-2 versus 5-10, a 5x ratio). */
    public static final double GLYCOGEN_STARVING_SHARE = 0.2;
    /** PROVISIONAL(physiology-fatigue-onset): awake game ticks before fatigue rises (fact sheet sleep_lapse_onset_h 16 h). */
    public static final long FATIGUE_ONSET_GAME_TICKS = 16 * 1000;
    /** PROVISIONAL(physiology-fatigue-rate): fatigue per awake game hour past the onset (lane pick: full at 40 h awake). */
    public static final double FATIGUE_PER_AWAKE_HOUR = 1.0 / 24.0;
    /** PROVISIONAL(physiology-lees-awake-half): Lees half-time awake, game ticks (§7.2a: 1 game day). */
    public static final double LEES_AWAKE_HALF_GAME_TICKS = 24000;

    // ---- sleep (§7.2b) ----
    /** PROVISIONAL(physiology-sleep-full-hours): hours asleep that clear fatigue fully (§7.2b: min(1, hours / 8)). */
    public static final double SLEEP_FULL_HOURS = 8.0;
    /** PROVISIONAL(physiology-sleep-lees-half): Lees half-time asleep, game hours (§7.2b: 12). */
    public static final double SLEEP_LEES_HALF_HOURS = 12.0;
    /**
     * PROVISIONAL(sleep-bonus-cap): the most a Sleep Quality night score can multiply the asleep rates (USER SQ-1
     * 2026-12-02: score / 6 above 6, capped; 1.25 is reached at score 7.5).
     */
    public static final double SLEEP_BONUS_CAP = 1.25;
    /** Sleep Quality's score at which the multiplier is 1 (USER SQ-1: its own "good sleep" line, {@code isGoodSleep} = score >= 6). */
    public static final double SLEEP_QUALITY_NEUTRAL_SCORE = 6.0;
    /** The multiplier of the worst night (USER SQ-1: 0.5 at score 0 and below). */
    public static final double SLEEP_QUALITY_FLOOR = 0.5;

    // ---- restoratives and the Lees (§7.2, §7.2a; part 2d) ----
    /** PROVISIONAL(physiology-brew-fatigue): fatigue every brew adds (§7.2a: +0.05). */
    public static final double BREW_FATIGUE = 0.05;
    /**
     * PROVISIONAL(physiology-lees-refuse): the Lees' capacity. USER(L-1): the body refuses a brew whose load would take the
     * Lees past this ({@code lees + load > 1}, the Lees read after the lazy decay); a load that fits exactly is taken.
     */
    public static final double LEES_CAPACITY = 1.0;
    /** PROVISIONAL(physiology-spent-nerve-lees): Spent Nerve holds while the Lees are at or over this (§7.2a, USER desk card 1: 0.3). */
    public static final double SPENT_NERVE_LEES = 0.3;
    /** PROVISIONAL(physiology-spent-nerve-mask): the adrenaline mask under Spent Nerve (§7.2a, USER desk card 1: x0.5). */
    public static final double SPENT_NERVE_MASK = 0.5;

    // ---- combat multipliers (§3.3, §6.3) ----
    /** PROVISIONAL(physiology-cold-power): melee and poise x (1 - this x cold steps) (§6.3: 0.03 per Homeostatic step). */
    public static final double COLD_POWER_PER_STEP = 0.03;
    /** PROVISIONAL(physiology-poise-glycogen-floor): player poise max x (this + (1 - this) x glycogen) (§3.3; lane floor). */
    public static final double POISE_GLYCOGEN_FLOOR = 0.5;
    /** PROVISIONAL(physiology-poise-regain-floor): poise regain x (this + (1 - this) x eff) (§3.3 "regain with reserve"; lane floor). */
    public static final double POISE_REGAIN_FLOOR = 0.5;

    // ---- band (§6.1) ----
    /** PROVISIONAL(physiology-band-spent): eff under this is SPENT (§6.1). */
    public static final double BAND_SPENT = 0.35;
    /** PROVISIONAL(physiology-band-worn): eff under this is WORN (§6.1). */
    public static final double BAND_WORN = 0.7;
    /** PROVISIONAL(physiology-band-worn-fatigue): fatigue at or over this is WORN (§6.1). */
    public static final double BAND_WORN_FATIGUE = 0.6;
    /** PROVISIONAL(physiology-band-surge): adrenaline at or over this, in a fight, is SURGE (§6.1). */
    public static final double BAND_SURGE = 0.5;

    // ---- the re-spike (§5.2, card B2g option 1; part 2b) ----
    /** PROVISIONAL(physiology-respike-size): a surge is this x I x {@link #RESPIKE_SHRINK}^n (§5.2 rule 3, §5.2a: 0.35). */
    public static final double RESPIKE_SIZE = 0.35;
    /** PROVISIONAL(physiology-respike-shrink): the per-recent-surge factor (§5.2 rule 3: 0.6). */
    public static final double RESPIKE_SHRINK = 0.6;
    /** PROVISIONAL(physiology-respike-ring): surge stamps kept (§5.2 rule 3: a ring of 4). */
    public static final int RESPIKE_RING = 4;
    /** PROVISIONAL(physiology-respike-window): n counts surges in this window, real ticks (§5.2 rule 3: 10 min). */
    public static final long RESPIKE_WINDOW_TICKS = 10 * 60 * 20;
    /** PROVISIONAL(physiology-respike-rate): at most one surge per this, real ticks (§5.2 rule 4: 20 s). */
    public static final long RESPIKE_RATE_TICKS = 20 * 20;
    /** PROVISIONAL(physiology-respike-cap): adrenaline gained by re-spikes per rolling window (§5.2 rule 4: 0.6). */
    public static final double RESPIKE_ROLLING_CAP = 0.6;
    /** PROVISIONAL(physiology-respike-boss-cap): the rolling cap for a boss phase surge (§5.2 rule 4: 0.9). */
    public static final double RESPIKE_BOSS_CAP = 0.9;
    // ---- fight intensity (§5.2a, USER R-2 design 1; part 2b2): size = RESPIKE_SIZE x I x RESPIKE_SHRINK^n ----
    /** PROVISIONAL(physiology-intensity-size-max): a surge's size is at most this (§5.2a: 0.9, the boss phase's ceiling). */
    public static final double INTENSITY_SIZE_MAX = 0.9;
    /** PROVISIONAL(physiology-intensity-numbers): fN = 1 + this x (min(N, cap) - 1) (§5.2a: 0.25). */
    public static final double INTENSITY_NUMBERS_STEP = 0.25;
    /** PROVISIONAL(physiology-intensity-numbers-cap): N counts at most this many threats (§5.2a: 5). */
    public static final int INTENSITY_NUMBERS_CAP = 5;
    /** PROVISIONAL(physiology-intensity-health): fH = 1 + this x (1 - health / max health) (§5.2a: 0.8). */
    public static final double INTENSITY_HEALTH = 0.8;
    /** PROVISIONAL(physiology-intensity-surprise): fS = 1 + this x S (§5.2a: 0.6). */
    public static final double INTENSITY_SURPRISE = 0.6;
    /** PROVISIONAL(physiology-intensity-ambush-range): a fresh threat engaging within this many blocks is surprise (§5.2a design 1 (b): 6). */
    public static final double INTENSITY_AMBUSH_RANGE = 6.0;
    /** PROVISIONAL(physiology-view-cone): the view cone's half-angle, degrees (§5.2a: 55). */
    public static final double VIEW_CONE_HALF_ANGLE = 55.0;

    /** PROVISIONAL(physiology-surge-strain): strain added per surge, of full reserve (§5.2 rule 5: 0.10). */
    public static final double SURGE_STRAIN = 0.10;
    /** PROVISIONAL(physiology-masked-debt-cap): an episode's strain over this forces the crash (§5.2 rule 5: 3 x full reserve). */
    public static final double MASKED_DEBT_CAP = 3.0;
    /** PROVISIONAL(physiology-mask-ceiling): masked time in the window that trips the ceiling (§5.2 rule 6: 12 min). */
    public static final long MASK_CEILING_TICKS = 12 * 60 * 20;
    /** PROVISIONAL(physiology-mask-window): the ceiling's rolling window, real ticks (§5.2 rule 6: 40 min). */
    public static final long MASK_WINDOW_TICKS = 40 * 60 * 20;
    /** PROVISIONAL(physiology-mask-rest): mask 0 for this long after the ceiling trips (§5.2 rule 6: 5 min unmasked). */
    public static final long MASK_REST_TICKS = 5 * 60 * 20;
    /** PROVISIONAL(physiology-threat-min): the least threat weight T that qualifies (§5.2 rule 2: 0.25). */
    public static final double THREAT_MIN = 0.25;
    /** PROVISIONAL(physiology-threat-player-health): the player's health in T's denominator, at least this (brief 2b: 20). */
    public static final double THREAT_PLAYER_HEALTH = 20.0;
    /** PROVISIONAL(physiology-threat-player-attack): the player's attack damage in T's denominator, at least this (brief 2b: 1). */
    public static final double THREAT_PLAYER_ATTACK = 1.0;
    /** PROVISIONAL(physiology-threat-range): a new target counts within this many blocks; the 2 Hz read drops past it (§5.2 rule 1: 24). */
    public static final double THREAT_RANGE = 24.0;
    /** PROVISIONAL(physiology-threat-set): threats tracked per player, the oldest dropped (§5.2 rule 9: 8). */
    public static final int THREAT_SET_MAX = 8;
    /** PROVISIONAL(physiology-threat-stale): a threat not refreshed for this long is dropped (§5.2 rule 9: 10 s). */
    public static final long THREAT_STALE_TICKS = 10 * 20;
    /** The threat read runs every this many ticks while a fight is on (§5.2 rule 9: 2 Hz). */
    public static final int THREAT_READ_TICKS = 10;

    // ---- alcohol (§9.3; part 2c1). Game clock: 1000 game ticks a game hour, 24000 a game day ----
    /** PROVISIONAL(physiology-consumption-body-mass): the one player body, grams (§9.3: 70 kg). */
    public static final double ALCOHOL_BODY_G = 70_000.0;
    /** PROVISIONAL(physiology-consumption-widmark-r): Widmark's r (§9.3: 0.62, the men's and women's midpoint). */
    public static final double ALCOHOL_WIDMARK_R = 0.62;
    /**
     * PROVISIONAL(physiology-consumption-absorption): absorption half-time, game ticks (lane pick: 150 = 9 game minutes,
     * fasted; with zero-order elimination the peak time grows with the dose: one drink peaks at about 30 min, three at
     * about 45 min, five at about 50 min, inside §9.3's 30-60 min fasted band).
     */
    public static final double ALCOHOL_ABS_HALF_GAME_TICKS = 150.0;
    /** PROVISIONAL(physiology-consumption-fed-saturation): vanilla saturation at or over this at drinking is "high" (lane pick). */
    public static final double ALCOHOL_FED_SATURATION = 10.0;
    /** PROVISIONAL(physiology-consumption-fed-half): the absorption half-time x this when fed (§9.3: doubled). */
    public static final double ALCOHOL_FED_HALF_SCALE = 2.0;
    /** PROVISIONAL(physiology-consumption-elimination): zero-order elimination, g/dL per game tick (§9.3: 0.015 per game hour). */
    public static final double ALCOHOL_ELIM_PER_GAME_TICK = 0.015 / 1000.0;
    /** PROVISIONAL(physiology-consumption-band-1): analgesic mask and the colder cold read (§9.3: 0.02). */
    public static final double BAC_BAND_ANALGESIC = 0.02;
    /** PROVISIONAL(physiology-consumption-band-2): block and bash window x0.9 (§9.3: 0.05). */
    public static final double BAC_BAND_JUDGMENT = 0.05;
    /** PROVISIONAL(physiology-consumption-band-3): dodge i-frames and swing damage (§9.3: 0.08). */
    public static final double BAC_BAND_COORDINATION = 0.08;
    /** PROVISIONAL(physiology-consumption-band-4): vomiting possible (§9.3: 0.15). */
    public static final double BAC_BAND_BALANCE = 0.15;
    /** PROVISIONAL(physiology-consumption-refuse): a drink whose peak would pass this is refused (§9.3: 0.25). */
    public static final double BAC_REFUSE = 0.25;
    /** PROVISIONAL(physiology-consumption-analgesic): penalties read max(reserve, this) at band 1 (§9.3: 0.15). */
    public static final double ALCOHOL_ANALGESIC_FLOOR = 0.15;
    /** PROVISIONAL(physiology-consumption-window): block and bash window x this at band 2 (§9.3: 0.9). */
    public static final double ALCOHOL_WINDOW_SCALE = 0.9;
    /** PROVISIONAL(physiology-consumption-iframes): dodge i-frames x this at band 3 (§9.3: 0.85). */
    public static final double ALCOHOL_IFRAME_SCALE = 0.85;
    /** PROVISIONAL(physiology-consumption-swing): swing damage x this at band 3 (§9.3: 0.95). */
    public static final double ALCOHOL_SWING_SCALE = 0.95;
    /** PROVISIONAL(physiology-consumption-vomit-rise): vomiting when the BAC rose this inside {@link #ALCOHOL_VOMIT_WINDOW_GAME_TICKS} (§9.3: 0.10). */
    public static final double ALCOHOL_VOMIT_RISE = 0.10;
    /** PROVISIONAL(physiology-consumption-vomit-window): the rise window, game ticks (§9.3: a game hour). */
    public static final long ALCOHOL_VOMIT_WINDOW_GAME_TICKS = 1000;
    /** PROVISIONAL(physiology-consumption-vomit-food): food points lost (§9.3: 2). */
    public static final int ALCOHOL_VOMIT_FOOD = 2;
    /** PROVISIONAL(physiology-consumption-vomit-water): Homeostatic water points lost (§9.3: 1). */
    public static final double ALCOHOL_VOMIT_WATER_POINTS = 1.0;
    /** PROVISIONAL(physiology-consumption-diuresis): urine per gram of ethanol, mL (§9.3: 10). */
    public static final double DIURESIS_ML_PER_G = 10.0;
    /** PROVISIONAL(physiology-consumption-water-point): mL per Homeostatic water point (§9.3: 0.42 L). */
    public static final double WATER_POINT_ML = 420.0;
    /** Homeostatic's exhaustion per water point ({@code WaterInfo.update}: 4.0; scout 2c §1). */
    public static final double WATER_EXHAUSTION_PER_POINT = 4.0;
    /** PROVISIONAL(physiology-consumption-diuresis-dry): diuresis is skipped while water is under this (§9.3: a quarter). */
    public static final double DIURESIS_DRY_WATER = 0.25;
    /** PROVISIONAL(physiology-consumption-hangover-peak): a peak at or over this leaves a hangover (§9.3: 0.05). */
    public static final double HANGOVER_MIN_PEAK = 0.05;
    /** PROVISIONAL(physiology-consumption-hangover-length): the hangover lasts peak / this game days (§9.3: 0.15). */
    public static final double HANGOVER_PEAK_PER_DAY = 0.15;
    /** PROVISIONAL(physiology-consumption-hangover-max): at most this many game days (§9.3: 1). */
    public static final double HANGOVER_MAX_DAYS = 1.0;
    /** Game ticks in a game day. */
    public static final long GAME_DAY_TICKS = 24000;
    /** PROVISIONAL(physiology-consumption-hangover-refill): reserve refill x this during a hangover (§9.3: 0.8). */
    public static final double HANGOVER_REFILL_SCALE = 0.8;
    /** PROVISIONAL(physiology-consumption-hangover-fatigue): fatigue reads + this during a hangover (§9.3: 0.1, a floor). */
    public static final double HANGOVER_FATIGUE = 0.1;
    /** PROVISIONAL(physiology-consumption-sleep): a night begun with BAC > 0 clears fatigue at x this (§9.3: 0.7). */
    public static final double ALCOHOL_SLEEP_FATIGUE_SCALE = 0.7;

    // ---- blood (§9.4, part 2c2) ----
    /** PROVISIONAL(physiology-consumption-blood-food): mL of swallowed blood worth one food point (§9.4: a 150 mL glass = 1). */
    public static final double BLOOD_ML_PER_FOOD = 150.0;
    /** PROVISIONAL(physiology-consumption-blood-saturation): saturation per {@link #BLOOD_ML_PER_FOOD} mL (§9.4: 0.3). */
    public static final double BLOOD_SATURATION_PER_FOOD = 0.3;
    /** PROVISIONAL(physiology-consumption-blood-gastric-half): the gut load's gastric half-time, game ticks (§9.4: one game hour). */
    public static final double BLOOD_GUT_HALF_GAME_TICKS = 1000.0;
    /** PROVISIONAL(physiology-consumption-blood-nausea-ml): the gut load past which the stomach turns, mL (§9.4: 300). */
    public static final double BLOOD_NAUSEA_ML = 300.0;
    /** PROVISIONAL(physiology-consumption-blood-nausea-ticks): vanilla Nausea length past the line (§9.4: 10 s). */
    public static final int BLOOD_NAUSEA_TICKS = 200;
    /** PROVISIONAL(physiology-consumption-blood-vomit): chance to vomit past the line (§9.4: 50 %). */
    public static final double BLOOD_VOMIT_CHANCE = 0.5;
    /** PROVISIONAL(physiology-consumption-blood-vomit-food): food points a vomit loses (§9.4: 2). */
    public static final int BLOOD_VOMIT_FOOD = 2;
    /** PROVISIONAL(physiology-consumption-blood-vomit-water): water points a vomit loses (§9.4: 1). */
    public static final double BLOOD_VOMIT_WATER_POINTS = 1.0;

    // ---- infection from raw blood (§9.4.1, part 2c2) ----
    /** PROVISIONAL(physiology-infection-onset-min): earliest onset after the drink, game ticks (§9.4.1: 12 game hours). */
    public static final long INFECTION_ONSET_MIN_GAME_TICKS = 12_000;
    /** PROVISIONAL(physiology-infection-onset-max): latest onset after the drink, game ticks (§9.4.1: 96 game hours). */
    public static final long INFECTION_ONSET_MAX_GAME_TICKS = 96_000;
    /** PROVISIONAL(physiology-infection-length-min): shortest illness, game ticks (§9.4.1: 4 game days). */
    public static final long INFECTION_LENGTH_MIN_GAME_TICKS = 4 * 24_000;
    /** PROVISIONAL(physiology-infection-length-max): longest illness, game ticks (§9.4.1: 7 game days). */
    public static final long INFECTION_LENGTH_MAX_GAME_TICKS = 7 * 24_000;
    /** PROVISIONAL(physiology-infection-immunity): no second roll for this long after recovery or a cure (§9.4.1: 3 game days). */
    public static final long INFECTION_IMMUNE_GAME_TICKS = 3 * 24_000;
    /** PROVISIONAL(physiology-infection-drain): diarrhoea, water points per game hour of illness (§9.4.1: 0.25). */
    public static final double INFECTION_DRAIN_POINTS_PER_HOUR = 0.25;
    /** Mechanical: the drain is paid in batches of at least this many game ticks of illness (one write per batch, not per read). */
    public static final long INFECTION_DRAIN_BATCH_GAME_TICKS = 100;
    /** PROVISIONAL(physiology-infection-fever-floor): fatigue reads + this while ill (§9.4.1: 0.15, a floor like the hangover's). */
    public static final double INFECTION_FEVER_FATIGUE = 0.15;
    /** PROVISIONAL(physiology-infection-refill): reserve refill x this while ill (§9.4.1: 0.7). */
    public static final double INFECTION_REFILL_SCALE = 0.7;
    /** PROVISIONAL(physiology-infection-cramps-per-day): seeded cramp bouts per game day (§9.4.1: two). */
    public static final int INFECTION_CRAMPS_PER_DAY = 2;
    /** PROVISIONAL(physiology-infection-cramp-window): a bout fires at a read within this many game ticks of its time (§9.4.1: a game hour). */
    public static final long INFECTION_CRAMP_WINDOW_GAME_TICKS = 1000;
    /** PROVISIONAL(physiology-infection-cramp-nausea): vanilla Nausea length of a cramp bout (§9.4.1: 6 s). */
    public static final int INFECTION_CRAMP_NAUSEA_TICKS = 120;
    /** PROVISIONAL(physiology-infection-cramp-vomit): chance a cramp bout vomits (§9.4.1: 25 %). */
    public static final double INFECTION_CRAMP_VOMIT_CHANCE = 0.25;
    /** PROVISIONAL(physiology-infection-food): food exhaustion x this while ill (§9.4.1: 1.2). */
    public static final double INFECTION_FOOD_EXHAUSTION_SCALE = 1.2;
    /** PROVISIONAL(physiology-infection-sleep): game ticks the illness's end moves earlier per game tick slept while ill (§9.4.1: 0.5 h an hour). */
    public static final double INFECTION_SLEEP_SHORTEN = 0.5;

    // ---- magic brews and mana (§9.5, §9.5.1, part 2c3) ----
    /** PROVISIONAL(physiology-consumption-stimulant-sleep): a night begun while masked clears fatigue at x this (§9.5: 0.8). */
    public static final double STIMULANT_SLEEP_FATIGUE_SCALE = 0.8;
    /**
     * PROVISIONAL(physiology-consumption-stimulant-length): mask length, server ticks, of a {@code stimulant: true} row whose
     * drink applied no timed effect (lane pick: 900, Witchery's Last Stand drunk).
     */
    public static final int STIMULANT_FALLBACK_TICKS = 900;
    /** PROVISIONAL(physiology-consumption-mana-jolt-reserve): reserve a Mana in a Bottle refill or drain jolt moves (§9.5: GUESS). */
    public static final double MANA_JOLT_RESERVE = 0.3;
    /** PROVISIONAL(physiology-consumption-mana-jolt-surge): adrenaline of a Mana in a Bottle surge jolt (§9.5: GUESS; over the crash threshold, so a crash lands later). */
    public static final double MANA_JOLT_SURGE = 0.35;
    /** Botania's Mana in a Bottle effect table length ({@code BottledManaItem.EFFECT_ACTIONS}, 15): the bottle's own draw. */
    public static final int BOTANIA_MANA_BOTTLE_ACTIONS = 15;

    // ---- the due queue (§3.4, mechanical) ----
    /** The due queue is polled once a second while it holds a player. */
    public static final int POLL_TICKS = 20;
}
