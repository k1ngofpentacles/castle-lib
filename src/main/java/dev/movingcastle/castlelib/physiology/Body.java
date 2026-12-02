package dev.movingcastle.castlelib.physiology;

import static dev.movingcastle.castlelib.physiology.PhysiologyTuning.*;

import java.util.function.Supplier;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.physiology.modifier.BodyStats;
import dev.movingcastle.castlelib.physiology.modifier.ModifierStore;
import dev.movingcastle.castlelib.physiology.restore.Restoratives;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.food.FoodData;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * The player body (design: docs/design/castle-lib-physiology.md §3; build note "Step 2: the body"). Nothing ticks: every
 * value is a closed-form curve from the stamps, brought to now when read (§3.4). Writes happen only at an action, a hit, a
 * surge, sleep, death, login/logout and the crash check. Server thread only.
 */
public final class Body {
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, CastleLib.MODID);

    /** {@code castlelib:body}, saved; copied through death, then reset to the soul fields ({@link BodyData#afterDeath}). */
    public static final Supplier<AttachmentType<BodyData>> BODY = ATTACHMENTS.register("body",
            () -> AttachmentType.builder(BodyData::new).serialize(BodyData.CODEC).copyOnDeath().build());

    private Body() {
    }

    // ---- clocks ----

    static long realNow(ServerPlayer p) {
        return p.server.getTickCount();
    }

    static long gameNow(ServerPlayer p) {
        return p.server.overworld().getGameTime();
    }

    static BodyData data(ServerPlayer p) {
        BodyData d = p.getData(BODY);
        if (d.stampReal == BodyData.UNSET) {
            d.stampReal = realNow(p);
        }
        if (d.stampGame == BodyData.UNSET) {
            d.stampGame = gameNow(p);
        }
        if (d.awakeSince == BodyData.UNSET) {
            d.awakeSince = gameNow(p);
        }
        BodyStats.table(p.server);
        return d;
    }

    // ---- body modifiers (step 3) ----

    /** The player's modifier store (for {@code BodyModifiers}; no write, no allocation). */
    public static ModifierStore modifiers(ServerPlayer player) {
        return player.getData(BODY).modifiers;
    }

    /** Brings the body to now and stamps it before a modifier change (so the change applies from this tick on). */
    public static void settle(ServerPlayer player) {
        if (!Physiology.applies(player)) {
            return;
        }
        BodyData d = data(player);
        crashCheck(player, d, realNow(player));
        commit(player, d, Env.of(player));
    }

    /** After a modifier change: band sync, attack speed, the due clock. */
    public static void changed(ServerPlayer player) {
        Physiology.afterWrite(player);
    }

    /**
     * The overworld game tick this body was born: stamped at the first join and at every respawn after a death
     * ({@code body_born}; horizons §5, "a new husk takes no Fitting for its first 10 min"). {@code Long.MIN_VALUE} when never
     * stamped (born long ago).
     */
    public static long bodyBorn(ServerPlayer player) {
        return player.getData(BODY).bodyBorn;
    }

    /** Stat {@code stat}'s compiled value now, {@code neutral} without a table or stat. */
    static double stat(BodyData d, ResourceLocation stat, long now, double neutral) {
        BodyStats.Table t = BodyStats.current();
        int i = t == null ? -1 : t.index(stat);
        return i < 0 ? neutral : d.modifiers.value(t, i, now);
    }

    /** Stat {@code stat}'s value at tick {@code tick} (any tick: the crash landing dated in the past). */
    static double statAt(BodyData d, ResourceLocation stat, long tick, double neutral) {
        BodyStats.Table t = BodyStats.current();
        int i = t == null ? -1 : t.index(stat);
        return i < 0 ? neutral : d.modifiers.at(t, i, tick);
    }

    /** A rate stat's clock between two ticks (plain elapsed ticks without a table or stat). */
    static double scaled(BodyData d, ResourceLocation stat, long from, long to) {
        BodyStats.Table t = BodyStats.current();
        int i = t == null ? -1 : t.index(stat);
        return i < 0 ? Math.max(0, to - from) : d.modifiers.scaledTicks(t, i, from, to);
    }

    /** The inverse of {@link #scaled}: the first tick the clock reaches {@code effective} from {@code from}. */
    static long reach(BodyData d, ResourceLocation stat, long from, double effective) {
        BodyStats.Table t = BodyStats.current();
        int i = t == null ? -1 : t.index(stat);
        return i < 0 ? from + (long) Math.ceil(Math.max(0.0, effective)) : d.modifiers.reachAt(t, i, from, effective);
    }

    /** The mask ceiling in ticks (§5.2 rule 6) x the {@code mask_ceiling} stat. */
    static long maskCeilingTicks(BodyData d, long now) {
        return Math.round(MASK_CEILING_TICKS * stat(d, BodyStats.MASK_CEILING, now, 1.0));
    }

    /** The reserve cap (§3.2 rule 3) x the {@code reserve_cap} stat at {@code at}. */
    static double cap(BodyData d, double glycogen, double fatigue, long at) {
        return BodyMath.cap(glycogen, fatigue) * statAt(d, BodyStats.RESERVE_CAP, at, 1.0);
    }

    // ---- reads ----

    /**
     * The body brought to now. Writes nothing, except the crash check: a crash that came due since the last write lands
     * here (and one that ran out ends here). Neutral ({@link BodyView#FRESH}) when physiology does not apply to the player.
     */
    public static BodyView read(ServerPlayer player) {
        if (!Physiology.applies(player)) {
            return BodyView.FRESH;
        }
        BodyData d = data(player);
        long now = realNow(player);
        crashCheck(player, d, now);
        Env env = Env.of(player);
        long game = gameNow(player);
        double[] v = advanced(d, now, game, env);
        return view(player, d, v, now, game, env);
    }

    /**
     * The adrenaline mask of §3.2 rule 5: 1, or 0 under the mask ceiling (§5.2 rule 6, part 2b: past 12 min masked in a
     * rolling 40 min, 0 until 5 min unmasked), then Spent Nerve (§7.2a, part 2d): ×0.5 while the Lees, brought to now, are
     * at or over 0.3. The ceiling's 0 stays 0.
     */
    public static double mask(ServerPlayer player) {
        if (!Physiology.applies(player)) {
            return 1.0;
        }
        BodyData d = data(player);
        if (maskCeiling(d, realNow(player))) {
            return 0.0;
        }
        double lees = BodyMath.decay(d.lees, Math.max(0, gameNow(player) - d.stampGame), LEES_AWAKE_HALF_GAME_TICKS);
        return lees >= SPENT_NERVE_LEES ? SPENT_NERVE_MASK : 1.0;
    }

    /** Start of the running masked interval, or UNSET when none runs (no armed episode, or the mask is off). */
    static long openMaskStart(BodyData d, long now) {
        if (!d.episode.armed() || d.maskOffUntil > now) {
            return BodyData.UNSET;
        }
        return Math.max(d.episode.start, d.maskOffUntil);
    }

    /** Masked ticks inside {@code [from, to]}: the closed log plus the running interval (taken to {@code to}). */
    static long maskedBetween(BodyData d, long from, long to, long now) {
        long sum = 0;
        for (int i = 0; i + 1 < d.maskLog.size(); i += 2) {
            sum += Math.max(0, Math.min(to, d.maskLog.get(i + 1)) - Math.max(from, d.maskLog.get(i)));
        }
        long open = openMaskStart(d, now);
        if (open != BodyData.UNSET) {
            sum += Math.max(0, Math.min(to, now) - Math.max(from, open));
        }
        return sum;
    }

    /** Closes the running masked interval at {@code at} into the log (a trip or the end of the episode). */
    static void closeMask(BodyData d, long at, long now) {
        long open = openMaskStart(d, now);
        if (open != BodyData.UNSET && at > open) {
            d.maskLog.add(open);
            d.maskLog.add(at);
        }
    }

    /**
     * The mask ceiling (§5.2 rule 6), brought to now: drops log entries no window or episode still needs, trips the ceiling
     * when the rolling window holds 12 min masked (dated at the tick it reached 12 min while running, else now) and holds
     * the mask at 0 for 5 min from the trip. Returns whether the mask is off now. A lazy write, as the crash check.
     */
    static boolean maskCeiling(BodyData d, long now) {
        long keepFrom = now - MASK_WINDOW_TICKS;
        if (d.episode.armed()) {
            keepFrom = Math.min(keepFrom, d.episode.start);
        }
        while (d.maskLog.size() >= 2 && d.maskLog.get(1) < keepFrom) {
            d.maskLog.remove(0);
            d.maskLog.remove(0);
        }
        if (d.maskOffUntil > now) {
            return true;
        }
        long total = maskedBetween(d, now - MASK_WINDOW_TICKS, now, now);
        long ceiling = maskCeilingTicks(d, now);
        if (total < ceiling) {
            return false;
        }
        long open = openMaskStart(d, now);
        long trip = open == BodyData.UNSET ? now : Math.max(open, now - (total - ceiling));
        closeMask(d, trip, now);
        d.maskOffUntil = trip + MASK_REST_TICKS;
        if (d.maskOffUntil <= now) {
            // read long after the trip: the rest already passed; what ran after it is masked again (the next read trips
            // again if the window still holds 12 min)
            return false;
        }
        return true;
    }

    /** The tick the running masked interval would trip the ceiling (ignoring the window's slide: a lower bound), or -1. */
    static long maskTripDue(BodyData d, long now) {
        if (d.maskOffUntil > now) {
            return d.maskOffUntil;
        }
        if (openMaskStart(d, now) == BodyData.UNSET) {
            return -1;
        }
        long total = maskedBetween(d, now - MASK_WINDOW_TICKS, now, now);
        return now + Math.max(0, maskCeilingTicks(d, now) - total);
    }

    /** The values as of now: reserve, adrenaline, strain, glycogen, fatigue, lees (no write). */
    static double[] advanced(BodyData d, long nowReal, long nowGame, Env env) {
        double dG = Math.max(0, nowGame - d.stampGame);
        // the real-time clocks run through the body-modifier rate stats (step 3; plain elapsed ticks with no source)
        double adrenaline = BodyMath.decay(d.adrenaline,
                scaled(d, BodyStats.ADRENALINE_FALL, d.stampReal, nowReal), ADRENALINE_HALF_TICKS);
        double strain = BodyMath.decay(d.strain, scaled(d, BodyStats.STRAIN_CLEARING, d.stampReal, nowReal),
                STRAIN_HALF_TICKS);
        double lees = BodyMath.decay(d.lees, dG, LEES_AWAKE_HALF_GAME_TICKS);
        // part 2c1: while the BAC is above 0, food refills glycogen at the starving rate (§9.3)
        double drunk = Math.min(dG, BodyAlcohol.drunkTicks(d.alcohol, d.stampGame, nowGame));
        double glycogen = BodyMath.glycogenRefill(BodyMath.glycogenRefill(d.glycogen, drunk, 0.0), dG - drunk, env.food);
        double fatigue = Math.min(1.0, d.fatigue + BodyMath.awakeFatigue(d.stampGame, Math.max(d.stampGame, nowGame),
                d.awakeSince) + (borrowDue(d, nowReal) ? d.borrowDebt : 0.0));
        // part 2c1: the hangover: fatigue reads +0.1 (a floor, never stored) and the reserve refills x0.8 (§9.3)
        boolean hangover = BodyAlcohol.hangover(d.alcohol, nowGame);
        // part 2c2: while ill, the fever reads +0.15 fatigue (unless Rosehip soothes it) and the reserve refills x0.7 (§9.4.1)
        double floor = (hangover ? HANGOVER_FATIGUE : 0.0) + BodyBlood.feverFatigue(d.infection, nowGame);
        // part 2c3 (§9.5): under a stimulant mask penalties read fatigue as at the mask's start (the stored value runs on)
        double fatigueRead = Math.min(1.0, BodyStimulant.shown(d.stimulant, fatigue, nowReal) + floor);
        double cap = cap(d, glycogen, fatigueRead, nowReal);
        double half = BodyMath.refillHalf(d.strain, env.steps, env.water,
                Math.min(1.0, BodyStimulant.shown(d.stimulant, d.fatigue, nowReal) + floor));
        double reserve = BodyMath.refill(d.reserve, cap,
                scaled(d, BodyStats.RESERVE_REFILL, d.stampReal, nowReal) * (hangover ? HANGOVER_REFILL_SCALE : 1.0)
                        * BodyBlood.refillScale(d.infection, nowGame),
                half);
        return new double[] {reserve, adrenaline, strain, glycogen, fatigue, lees};
    }

    /** Whether borrowed fatigue is owed back by {@code now} (part 2d). */
    static boolean borrowDue(BodyData d, long now) {
        return d.borrowDebt > 0 && now >= d.borrowUntil;
    }

    /** The tick the stored adrenaline falls under the crash threshold, through the adrenaline-fall modifiers. */
    static long crashDue(BodyData d) {
        if (d.adrenaline <= CRASH_THRESHOLD) {
            return d.stampReal;
        }
        double effective = ADRENALINE_HALF_TICKS * Math.log(d.adrenaline / CRASH_THRESHOLD) / Math.log(2.0);
        return reach(d, BodyStats.ADRENALINE_FALL, d.stampReal, effective);
    }

    private static BodyView view(ServerPlayer player, BodyData d, double[] v, long now, long game, Env env) {
        boolean crash = d.crashUntil > now;
        double mask = mask(player);
        // part 2c1 (§9.3): the analgesic mask (max with adrenaline's), the hangover's fatigue floor, the colder cold read
        double bac = BodyAlcohol.bacAt(d.alcohol, game);
        boolean hangover = BodyAlcohol.hangover(d.alcohol, game);
        double eff = BodyAlcohol.analgesic(BodyMath.eff(v[0], v[1], mask, crash), bac);
        // part 2c2 (§9.4.1): the fever's floor adds to the hangover's
        double floor = (hangover ? HANGOVER_FATIGUE : 0.0) + BodyBlood.feverFatigue(d.infection, game);
        // part 2c3 (§9.5): the stimulant mask shows fatigue as at its start
        double shown = BodyStimulant.shown(d.stimulant, v[4], now);
        double fatigue = floor > 0 ? Math.min(1.0, shown + floor) : shown;
        boolean fight = d.combatUntil > now;
        byte band = band(eff, v[1], fatigue, crash, fight, env.steps, crash && d.tremorUntil > now);
        return new BodyView(v[0], v[1], v[2], v[3], fatigue, v[5], mask, eff, crash, d.crashUntil, fight,
                BodyAlcohol.coldSteps(env.steps, bac), env.water, band, bac, hangover, d.infection.illAt(game));
    }

    /** The §6.1 band, first match wins. */
    public static byte band(double eff, double adrenaline, double fatigue, boolean crash, boolean fight, int coreSteps) {
        int b;
        if (crash) {
            b = BodyBand.CRASH;
        } else if (adrenaline >= BAND_SURGE && fight) {
            b = BodyBand.SURGE;
        } else if (eff < BAND_SPENT) {
            b = BodyBand.SPENT;
        } else if (eff < BAND_WORN || fatigue >= BAND_WORN_FATIGUE) {
            b = BodyBand.WORN;
        } else {
            b = BodyBand.FRESH;
        }
        return BodyBand.pack(b, coreSteps < 0, coreSteps > 0);
    }

    /** The §6.1 band with the crash tremor flag (part 2d). */
    public static byte band(double eff, double adrenaline, double fatigue, boolean crash, boolean fight, int coreSteps,
                            boolean tremor) {
        byte b = band(eff, adrenaline, fatigue, crash, fight, coreSteps);
        return tremor ? (byte) (b | BodyBand.TREMOR) : b;
    }

    // ---- writes ----

    /** Brings the stored values to now and stamps them (the start of every write). */
    static void commit(ServerPlayer player, BodyData d, Env env) {
        long now = realNow(player);
        long game = gameNow(player);
        double[] v = advanced(d, now, game, env);
        d.reserve = v[0];
        d.adrenaline = v[1];
        d.strain = v[2];
        d.glycogen = v[3];
        d.fatigue = v[4];
        d.lees = v[5];
        if (borrowDue(d, now)) {
            d.borrowDebt = 0.0; // returned into fatigue by advanced()
        }
        d.stampReal = Math.max(d.stampReal, now);
        d.stampGame = Math.max(d.stampGame, game);
        d.modifiers.prune(d.stampReal);
        // part 2c1: the alcohol curve re-bases to now and pays the diuresis of what it absorbed (a no-op when sober)
        // (every write ends in Physiology.afterWrite, which syncs whatever changed)
        BodyAlcohol.settle(player, d, game, true);
    }

    /**
     * Effort (§3.2 rule 2): spends {@code cost} of reserve (x the low-water factor), plus the sprint since the last action
     * while the fight is on. What the reserve cannot cover goes to strain x {@code strainShare}.
     */
    public static void spend(ServerPlayer player, double cost, double strainShare) {
        if (!Physiology.applies(player) || cost <= 0) {
            return;
        }
        BodyData d = data(player);
        long now = realNow(player);
        crashCheck(player, d, now);
        Env env = Env.of(player);
        commit(player, d, env);
        double total = cost + sprintCharge(player, d, now);
        if (env.water < LOW_WATER) {
            total *= COST_LOW_WATER;
        }
        double share = Math.max(0.0, strainShare);
        if (d.reserve >= total) {
            d.reserve -= total;
        } else {
            double spill = (total - d.reserve) * share * stat(d, BodyStats.STRAIN_PER_ACTION, now, 1.0);
            d.reserve = 0.0;
            d.strain += spill;
            if (d.episode.armed()) {
                d.episode.strain += spill;
            }
        }
        if (d.episode.armed()) {
            d.episode.work += total;
        }
        debtCheck(player, d, now);
        after(player, d, env);
    }

    /** Sprint cm since the last charge, as reserve, while the fight is on; restarts the count otherwise. */
    private static double sprintCharge(ServerPlayer player, BodyData d, long now) {
        long cm = sprintStat(player);
        if (d.combatUntil <= now || cm < 0) {
            d.sprintCm = -1;
            return 0.0;
        }
        double charge = d.sprintCm >= 0 && cm > d.sprintCm ? (cm - d.sprintCm) / 100.0 * COST_SPRINT_PER_BLOCK : 0.0;
        d.sprintCm = cm;
        return charge;
    }

    private static long sprintStat(ServerPlayer player) {
        try {
            return player.getStats().getValue(Stats.CUSTOM.get(Stats.SPRINT_ONE_CM));
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /** The fight is on for {@link PhysiologyTuning#FIGHT_TICKS} from now (a hit taken or dealt against a living hostile). */
    public static void markFight(ServerPlayer player) {
        if (!Physiology.applies(player)) {
            return;
        }
        BodyData d = data(player);
        long now = realNow(player);
        crashCheck(player, d, now);
        Env env = Env.of(player);
        commit(player, d, env);
        if (d.combatUntil <= now) {
            d.sprintCm = sprintStat(player);
        }
        d.combatUntil = now + FIGHT_TICKS;
        after(player, d, env);
    }

    /**
     * A surge (§3.2 rule 4, minimal: the threat rules are part 2b): adrenaline rises by {@code amount} at once (the 2-3 s
     * onset modelled as instant), at most to 1. Arms the episode the crash will close when it rose to the crash threshold.
     * Posts {@link SurgeEvent}.
     */
    public static void surge(ServerPlayer player, double amount) {
        surge(player, amount * peakScale(player), 0.0);
    }

    /** The {@code adrenaline_peak} stat now (a cost makes every surge smaller; 1 with no source). */
    static double peakScale(ServerPlayer player) {
        if (!Physiology.applies(player)) {
            return 1.0;
        }
        return stat(data(player), BodyStats.ADRENALINE_PEAK, realNow(player), 1.0);
    }

    /**
     * A surge that also adds {@code strain} (the re-spike's debt, §5.2 rule 5: nothing cancels it). Masked debt (the
     * episode's strain) over {@link PhysiologyTuning#MASKED_DEBT_CAP} lands the crash at once.
     */
    static void surge(ServerPlayer player, double amount, double strain) {
        if (!Physiology.applies(player) || amount <= 0) {
            return;
        }
        BodyData d = data(player);
        long now = realNow(player);
        crashCheck(player, d, now);
        Env env = Env.of(player);
        commit(player, d, env);
        d.adrenaline = Math.min(1.0, d.adrenaline + amount);
        if (!d.episode.armed() && d.adrenaline > CRASH_THRESHOLD) {
            d.episode.clear();
            d.episode.start = now;
        }
        if (d.episode.armed()) {
            d.episode.surges++;
        }
        if (strain > 0) {
            d.strain += strain;
            if (d.episode.armed()) {
                d.episode.strain += strain;
            }
        }
        NeoForge.EVENT_BUS.post(new SurgeEvent(player, amount));
        debtCheck(player, d, now);
        after(player, d, env);
    }

    /** §5.2 rule 5: masked debt over 3 x full reserve drops the mask at once (a forced crash, dated now). */
    private static void debtCheck(ServerPlayer player, BodyData d, long now) {
        if (d.episode.armed() && d.episode.strain > MASKED_DEBT_CAP) {
            land(player, d, now, now);
        }
    }

    /**
     * The crash check (§3.2 rule 6): an armed episode whose adrenaline has fallen under the threshold lands its debt, dated
     * at the tick it fell; a running crash past its end ends. Posts {@link CrashEvent}s.
     */
    static void crashCheck(ServerPlayer player, BodyData d, long now) {
        // part 2c1: alcohol's lazy events (vomiting, the hangover's start and end) settle at the same read points
        if (BodyAlcohol.settle(player, d, gameNow(player), false)) {
            Physiology.afterWrite(player);
        }
        // part 2c2: the infection's drain, cramp bouts and recovery settle at the same read points (§9.4.1)
        if (BodyBlood.settle(player, d, gameNow(player))) {
            Physiology.afterWrite(player);
        }
        if (d.episode.armed()) {
            long due = crashDue(d);
            if (due <= now) {
                land(player, d, due, now);
                Physiology.afterWrite(player);
            }
        }
        if (d.crashUntil > 0 && d.crashUntil <= now) {
            d.crashUntil = 0;
            d.tremorUntil = 0;
            NeoForge.EVENT_BUS.post(new CrashEvent.End(player));
            Physiology.afterWrite(player);
        }
    }

    private static void land(ServerPlayer player, BodyData d, long due, long now) {
        Env env = Env.of(player);
        commit(player, d, env);
        // the masked minutes of this episode as the mask ceiling recorded them (time under the ceiling is not masked)
        long masked = maskedBetween(d, d.episode.start, due, now);
        closeMask(d, due, now);
        long until = due + Math.round(BodyMath.crashLength(masked) * statAt(d, BodyStats.CRASH_LENGTH, due, 1.0));
        d.crashUntil = Math.max(d.crashUntil, until);
        double fightStrain = d.episode.strain;
        if (fightStrain > 0) {
            player.causeFoodExhaustion((float) (fightStrain * FOOD_EXHAUSTION_PER_STRAIN));
            double heat = env.steps > 0 ? 1.0 + WATER_HEAT_PER_STEP * env.steps : 1.0;
            Physiology.environment().addWaterExhaustion(player, (float) (fightStrain * WATER_EXHAUSTION_PER_STRAIN * heat));
        }
        d.glycogen = Math.max(0.0, d.glycogen - d.episode.work * GLYCOGEN_PER_WORK
                * statAt(d, BodyStats.GLYCOGEN_BURN, due, 1.0));
        d.tremorUntil = d.crashUntil;
        d.fatigue = Math.min(1.0, d.fatigue + d.episode.surges * FATIGUE_PER_SURGE
                + masked / 1200.0 * FATIGUE_PER_MASKED_MINUTE);
        d.episode.clear();
        NeoForge.EVENT_BUS.post(new CrashEvent.Start(player, d.crashUntil));
        if (d.crashUntil <= now) {
            // landed late (offline, asleep): it is already over
            d.crashUntil = 0;
            d.tremorUntil = 0;
            NeoForge.EVENT_BUS.post(new CrashEvent.End(player));
        }
    }

    /** Bed: the overworld day time (§7.2b) and the bed position (Sleep Quality reads it at waking; not saved). */
    static void toBed(ServerPlayer player, net.minecraft.core.BlockPos pos) {
        if (!Physiology.applies(player)) {
            return;
        }
        BodyData d = data(player);
        d.bedDayTime = player.server.overworld().getDayTime();
        d.bedPos = pos == null ? null : pos.immutable();
    }

    /**
     * Waking (§7.2b): reads the hours once; fatigue clears {@code min(1, hours / 8)} of itself, the Lees decay at the asleep
     * half-time, and every other value passes the hours (reserve and glycogen refill, adrenaline and strain decay).
     */
    static void wake(ServerPlayer player, double quality) {
        if (!Physiology.applies(player)) {
            return;
        }
        BodyData d = data(player);
        if (d.bedDayTime < 0) {
            return;
        }
        double hours = Math.max(0, player.server.overworld().getDayTime() - d.bedDayTime) / 1000.0;
        d.bedDayTime = -1;
        long now = realNow(player);
        crashCheck(player, d, now);
        Env env = Env.of(player);
        commit(player, d, env);
        sleep(d, hours, quality, env);
        d.awakeSince = gameNow(player);
        crashCheck(player, d, now);
        after(player, d, env);
    }

    /** The asleep rates over {@code hours} on stored values (pure; tests call it). */
    static void sleep(BodyData d, double hours, double quality, Env env) {
        double ticks = hours * 1000.0;
        long shift = (long) ticks;
        // part 2d: the night passes for the restorative stamps too (real ticks: moved back by the night); borrowed fatigue
        // due during the night returns before the night clears it
        d.modifiers.shiftTimed(-shift);
        if (d.stampReal != BodyData.UNSET) {
            d.modifiers.prune(d.stampReal);
        }
        if (d.borrowDebt > 0) {
            d.borrowUntil -= shift;
            if (d.stampReal == BodyData.UNSET || d.borrowUntil <= d.stampReal) {
                d.fatigue = Math.min(1.0, d.fatigue + d.borrowDebt);
                d.borrowDebt = 0.0;
            }
        }
        // step 3: sleep clears fatigue only down to the fatigue floor (a sum stat, 0 with no source)
        long at = d.stampReal == BodyData.UNSET ? Long.MIN_VALUE : d.stampReal;
        // part 2c1 (§9.3): a night begun with BAC > 0 clears fatigue at x0.7 of the asleep rate; glycogen refills at the
        // starving rate while the BAC is above 0; then the night passes for the curve and the hangover
        boolean drunk = d.alcohol.active();
        long from = d.stampGame != BodyData.UNSET ? d.stampGame : d.alcohol.ethStamp;
        double drunkTicks = drunk ? Math.min(ticks, BodyAlcohol.drunkTicks(d.alcohol, from, from + shift)) : 0.0;
        // part 2c3 (§9.5): a night begun under a stimulant mask clears fatigue at x0.8 (both scales apply when both hold)
        d.fatigue = BodyMath.sleepFatigue(d.fatigue, hours, quality * (drunk ? ALCOHOL_SLEEP_FATIGUE_SCALE : 1.0)
                        * BodyStimulant.sleepScale(d, at), statAt(d, BodyStats.FATIGUE_FLOOR, at, 0.0));
        BodyStimulant.shiftNight(d, shift, at);
        d.lees = BodyMath.sleepLees(d.lees, hours, quality);
        double shownFatigue = BodyStimulant.shown(d.stimulant, d.fatigue, at);
        double half = BodyMath.refillHalf(d.strain, env.steps, env.water, shownFatigue);
        d.adrenaline = BodyMath.decay(d.adrenaline, ticks, ADRENALINE_HALF_TICKS);
        d.strain = BodyMath.decay(d.strain, ticks, STRAIN_HALF_TICKS);
        d.glycogen = BodyMath.glycogenRefill(BodyMath.glycogenRefill(d.glycogen, drunkTicks, 0.0), ticks - drunkTicks,
                env.food);
        BodyAlcohol.shiftNight(d.alcohol, shift);
        // part 2c2 (§9.4.1): a night while ill moves the illness's end 0.5 h earlier per hour slept; the night passes for
        // the infection's stamps and the blood gut load
        BodyBlood.shiftNight(d, shift);
        d.reserve = BodyMath.refill(d.reserve, cap(d, d.glycogen, shownFatigue, at), ticks, half);
        // a running crash passes the night too; an armed episode whose adrenaline fell under the threshold lands at waking
        if (d.crashUntil > 0) {
            d.crashUntil = Math.max(1, d.crashUntil - shift);
        }
        if (d.tremorUntil > 0) {
            d.tremorUntil = Math.max(1, d.tremorUntil - shift);
        }
        d.combatUntil = 0;
    }

    /**
     * Applies the restorative row {@code id} (an {@code id} row of {@code castlelib/restoratives}) at full efficacy: the
     * entry point for areas and rites other mods own (the Ordo aura, the spa). Returns false when no such row exists or
     * physiology does not apply. No Lees, no brew fatigue (brews use {@code Restoratives.useRestorative}).
     */
    public static boolean applyTimed(ServerPlayer player, net.minecraft.resources.ResourceLocation id) {
        return Restoratives.apply(player, id);
    }

    /** After a death (Clone, LOWEST, after NeoForge copied the attachment): only the soul stays. */
    static void afterDeath(ServerPlayer original, ServerPlayer fresh) {
        BodyData old = original.getData(BODY);
        if (old.stampReal != BodyData.UNSET && Physiology.applies(original)) {
            commit(original, old, Env.of(original));
        }
        BodyData born = BodyData.afterDeath(old);
        born.bodyBorn = gameNow(fresh);
        fresh.getData(BODY).copyFrom(born);
    }

    /** Logout: values to now, so the rebase at login pauses the real-time clocks while away. */
    static void logout(ServerPlayer player) {
        if (!Physiology.applies(player)) {
            return;
        }
        BodyData d = data(player);
        crashCheck(player, d, realNow(player));
        commit(player, d, Env.of(player));
    }

    /**
     * Login: real-time stamps are server ticks, which restart with the server, so they are shifted to now (time away does
     * not run the real-time clocks; the game clock runs as the world did). Then the band is sent and the clock armed.
     */
    static void login(ServerPlayer player) {
        BodyData d = player.getData(BODY);
        if (d.bodyBorn == BodyData.UNSET) {
            // first join: the first body is born now (body_born, step 3)
            d.bodyBorn = gameNow(player);
        }
        if (!Physiology.applies(player)) {
            return;
        }
        d.lastBand = -1;
        d.lastConsume = -1;
        if (d.stampReal != BodyData.UNSET) {
            long shift = realNow(player) - d.stampReal;
            d.stampReal += shift;
            if (d.crashUntil > 0) {
                d.crashUntil += shift;
            }
            if (d.combatUntil > 0) {
                d.combatUntil += shift;
            }
            if (d.episode.armed()) {
                d.episode.start += shift;
            }
            d.surges.replaceAll(t -> t + shift);
            d.maskLog.replaceAll(t -> t + shift);
            d.gainTicks.replaceAll(t -> t + shift);
            if (d.maskOffUntil != BodyData.UNSET) {
                d.maskOffUntil += shift;
            }
            if (d.tremorUntil > 0) {
                d.tremorUntil += shift;
            }
            if (d.borrowDebt > 0) {
                d.borrowUntil += shift;
            }
            if (d.stimulant.until > 0) {
                d.stimulant.until += shift;
            }
            d.modifiers.shiftTimed(shift);
        }
        Physiology.afterWrite(player);
    }

    /** End of a write: band sync on change, the attack-speed refresh, the due clock. */
    private static void after(ServerPlayer player, BodyData d, Env env) {
        Physiology.afterWrite(player);
    }

    /** Sends the band when it changed; returns the view used. */
    static BodyView sync(ServerPlayer player) {
        BodyView v = read(player);
        BodyData d = data(player);
        int band = v.band() & 0xFF;
        int last = d.lastBand < 0 ? BodyBand.FRESH : d.lastBand;
        if (band != last || d.lastBand < 0 && band != BodyBand.FRESH) {
            d.lastBand = band;
            if (Physiology.syncs(player)) {
                PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
                        new BodyBandPayload(player.getId(), v.band()));
            }
        } else if (d.lastBand < 0) {
            d.lastBand = band;
        }
        // part 2c1: the consumption band, on change only (and once after login or respawn), with its expected end
        // part 2c2: bit 4 the illness (§9.4.1); the expected end is the earliest of the alcohol band's and the illness's
        int consume = BodyAlcohol.consumeByte(v.bac(), v.hangover()) | (v.ill() ? BodyBlood.ILL_BIT : 0);
        if (consume != d.lastConsume) {
            d.lastConsume = consume;
            long game = gameNow(player);
            long alcoholEnd = BodyAlcohol.bandEnd(d.alcohol, game);
            long illEnd = BodyBlood.illEnd(d.infection, game);
            d.lastConsumeUntil = alcoholEnd < 0 ? illEnd : illEnd < 0 ? alcoholEnd : Math.min(alcoholEnd, illEnd);
            if (Physiology.syncs(player)) {
                PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
                        new ConsumeBandPayload(player.getId(), (byte) consume, d.lastConsumeUntil));
            }
        }
        return v;
    }

    /** The next server tick something can change on its own (crash due or end, fight end, band crossing), or -1. */
    static long nextDue(ServerPlayer player, BodyView v) {
        BodyData d = data(player);
        long now = realNow(player);
        long due = Long.MAX_VALUE;
        if (d.episode.armed()) {
            due = Math.min(due, crashDue(d));
        }
        if (d.borrowDebt > 0) {
            due = Math.min(due, d.borrowUntil);
        }
        // part 2c3: the stimulant mask's end (fatigue shows again: the band may change)
        if (d.stimulant.active(now)) {
            due = Math.min(due, d.stimulant.until);
        }
        if (d.crashUntil > 0) {
            due = Math.min(due, d.crashUntil);
        }
        if (d.combatUntil > now) {
            due = Math.min(due, d.combatUntil);
        }
        long trip = maskTripDue(d, now);
        if (trip >= 0) {
            due = Math.min(due, trip);
        }
        // part 2c1: alcohol's next change (vomiting, a band crossing, the zero and the hangover's start, its end), game
        // clock read as server ticks from now
        long game = gameNow(player);
        long alcohol = BodyAlcohol.nextDueGame(d.alcohol, game);
        if (alcohol >= 0) {
            due = Math.min(due, now + Math.max(0, alcohol - game));
        }
        // part 2c2: the infection's onset and end only (§9.4.1: nothing else ticks)
        long infection = BodyBlood.nextDueGame(d.infection, game);
        if (infection >= 0) {
            due = Math.min(due, now + Math.max(0, infection - game));
        }
        int band = BodyBand.band(v.band());
        if (band == BodyBand.SURGE && v.adrenaline() > BAND_SURGE) {
            due = Math.min(due, reach(d, BodyStats.ADRENALINE_FALL, now, ADRENALINE_HALF_TICKS
                    * Math.log(v.adrenaline() / BAND_SURGE) / Math.log(2.0)));
        }
        if (band == BodyBand.SPENT || band == BodyBand.WORN) {
            double target = band == BodyBand.SPENT ? BAND_SPENT : BAND_WORN;
            Env env = Env.of(player);
            double cap = cap(d, v.glycogen(), v.fatigue(), now);
            double t = BodyMath.refillTicksTo(v.reserve(), target, cap,
                    BodyMath.refillHalf(v.strain(), env.steps, env.water, v.fatigue()));
            if (t >= 0) {
                long reached = reach(d, BodyStats.RESERVE_REFILL, now, t);
                if (reached != Long.MAX_VALUE) {
                    due = Math.min(due, reached + 1);
                }
            }
        }
        return due == Long.MAX_VALUE ? -1 : Math.max(due, now);
    }

    /** The environment as read once per write: core steps, water, food share. */
    record Env(int steps, double water, double food) {
        static Env of(ServerPlayer player) {
            BodyEnvironment e = Physiology.environment();
            FoodData food = player.getFoodData();
            double share = food.getSaturationLevel() > 0 ? 1.0 : food.getFoodLevel() / 20.0;
            return new Env(e.coreSteps(player), e.water(player), share);
        }
    }
}
