package dev.movingcastle.castlelib.physiology;

import static dev.movingcastle.castlelib.physiology.PhysiologyTuning.*;

import dev.movingcastle.castlelib.physiology.consume.WitcheryVampires;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;

/**
 * Blood and the gut infection on the body (§9.4, §9.4.1, §9.4.1a; part 2c2). A drink of blood is food (physiology's own
 * vanilla {@link FoodData} write), a gut load that can turn the stomach past 300 mL, and a seeded chance of a gut
 * infection. The infection is three stamps (onset, end, immunity); nothing ticks: the due queue wakes at onset and end, and
 * every symptom is read at the read points ({@code Body.crashCheck}): the diarrhoea drain through the water seam (not
 * blunted when dry), the fever's fatigue floor and slower refill (state multipliers, as 2c1's hangover, not BodyModifiers
 * sources), seeded cramp bouts, food exhaustion x1.2 ({@code PlayerFoodExhaustionMixin}). No health damage. Vampires
 * (Witchery) take none of it. Game clock. Server thread.
 */
public final class BodyBlood {
    /** Consumption band bit: the infection is in its illness (bits 0-2 the BAC band, bit 3 the hangover). */
    public static final int ILL_BIT = 0x10;

    private BodyBlood() {
    }

    // ---- the drink ----

    /**
     * A drink of {@code ml} blood with infection chance {@code chance} (0 for cooked blood): nothing for a Witchery vampire
     * or when physiology does not apply; otherwise food, the gut load (nausea and a 50 % vomit past 300 mL) and one roll.
     */
    public static void drink(ServerPlayer player, double ml, double chance) {
        if (!Physiology.applies(player) || !(ml > 0) || WitcheryVampires.isVampire(player)) {
            return;
        }
        drinkWith(player, ml, chance, player.getRandom());
    }

    /** {@link #drink} with the random source given (tests seed it). */
    static void drinkWith(ServerPlayer player, double ml, double chance, RandomSource random) {
        BodyData d = Body.data(player);
        Body.crashCheck(player, d, Body.realNow(player));
        Body.commit(player, d, Body.Env.of(player));
        long game = Body.gameNow(player);
        // food: 1 point and 0.3 saturation per 150 mL; the part of a point left over is carried to the next drink
        FoodData food = player.getFoodData();
        double points = ml / BLOOD_ML_PER_FOOD + d.blood.foodCarry;
        int whole = (int) Math.floor(points + 1e-9);
        d.blood.foodCarry = Math.max(0.0, points - whole);
        food.setFoodLevel(Math.min(20, food.getFoodLevel() + whole));
        food.setSaturation((float) Math.min(food.getFoodLevel(),
                food.getSaturationLevel() + ml / BLOOD_ML_PER_FOOD * BLOOD_SATURATION_PER_FOOD));
        // the gut load
        double gut = d.blood.gutAt(game) + ml;
        d.blood.gutMl = gut;
        d.blood.gutStamp = game;
        if (gut > BLOOD_NAUSEA_ML) {
            player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, BLOOD_NAUSEA_TICKS));
            if (random.nextDouble() < BLOOD_VOMIT_CHANCE) {
                vomit(player, d, BLOOD_VOMIT_FOOD, BLOOD_VOMIT_WATER_POINTS);
            }
        }
        roll(d.infection, game, chance, random);
        Physiology.afterWrite(player);
    }

    /**
     * One infection roll at {@code game} (pure on the state): none when the chance is 0, while infected (incubating or ill)
     * or immune; else onset 12-96 game hours and illness 4-7 game days, drawn now. Returns whether it took.
     */
    static boolean roll(InfectionState s, long game, double chance, RandomSource random) {
        if (!(chance > 0) || s.infected() || game < s.immuneUntil) {
            return false;
        }
        if (random.nextDouble() >= chance) {
            return false;
        }
        long onset = game + INFECTION_ONSET_MIN_GAME_TICKS
                + (long) (random.nextDouble() * (INFECTION_ONSET_MAX_GAME_TICKS - INFECTION_ONSET_MIN_GAME_TICKS));
        long length = INFECTION_LENGTH_MIN_GAME_TICKS
                + (long) (random.nextDouble() * (INFECTION_LENGTH_MAX_GAME_TICKS - INFECTION_LENGTH_MIN_GAME_TICKS));
        s.onset = onset;
        s.end = onset + length;
        s.seed = random.nextLong();
        s.paidTo = BodyData.UNSET;
        s.crampSeen = BodyData.UNSET;
        s.sootheUntil = 0;
        return true;
    }

    /** A vomit: the blood gut load is lost, {@code food} food points and {@code water} water points. */
    private static void vomit(ServerPlayer player, BodyData d, int food, double water) {
        d.blood.empty();
        FoodData f = player.getFoodData();
        f.setFoodLevel(Math.max(0, f.getFoodLevel() - food));
        f.setSaturation(Math.min(f.getSaturationLevel(), f.getFoodLevel()));
        Physiology.environment().addWaterExhaustion(player, (float) (water * WATER_EXHAUSTION_PER_POINT));
        player.displayClientMessage(Component.translatable(BodyAlcohol.VOMIT_KEY), true);
    }

    // ---- the verbs ----

    /**
     * {@code ends_infection} (§9.4.1a, the Purge Draught): while ill, the course ends now and 3 game days of immunity start;
     * returns true. Not ill (well, incubating, or physiology off): nothing, false (the draught is then not used up).
     */
    public static boolean endsInfection(ServerPlayer player) {
        if (!Physiology.applies(player)) {
            return false;
        }
        BodyData d = Body.data(player);
        Body.crashCheck(player, d, Body.realNow(player));
        long game = Body.gameNow(player);
        if (!d.infection.illAt(game)) {
            return false;
        }
        Body.commit(player, d, Body.Env.of(player));
        settle(player, d, game);
        d.infection.end = game;
        d.infection.recover(game);
        Physiology.afterWrite(player);
        return true;
    }

    /**
     * {@code soothe_infection} (§9.4.1 table, Rosehip Syrup): while ill, the cramp bouts and the fever floor stop for
     * {@code ticks} game ticks (the drain and the slower refill stay). Nothing while well. Pure on the state.
     */
    static void soothe(BodyData d, long game, long ticks) {
        if (d.infection.illAt(game) && ticks > 0) {
            d.infection.sootheUntil = Math.max(d.infection.sootheUntil, game + ticks);
        }
    }

    /** Whether the player is ill now (false when physiology does not apply). */
    public static boolean ill(ServerPlayer player) {
        return Physiology.applies(player) && player.getData(Body.BODY).infection.illAt(Body.gameNow(player));
    }

    /**
     * The food exhaustion scale for {@code player} (x1.2 while ill; 1 otherwise). Called for every
     * {@code Player.causeFoodExhaustion}: an attachment lookup and two compares for a well player.
     */
    public static float exhaustionScale(Player player) {
        if (!(player instanceof ServerPlayer sp) || !sp.hasData(Body.BODY.get())) {
            return 1.0F;
        }
        InfectionState s = sp.getData(Body.BODY).infection;
        if (!s.infected() || !Physiology.applies(sp)) {
            return 1.0F;
        }
        return s.illAt(Body.gameNow(sp)) ? (float) INFECTION_FOOD_EXHAUSTION_SCALE : 1.0F;
    }

    // ---- reads (pure on the state) ----

    /** The fever's fatigue floor at {@code game}: +0.15 while ill and not soothed. */
    static double feverFatigue(InfectionState s, long game) {
        return s.illAt(game) && !s.soothedAt(game) ? INFECTION_FEVER_FATIGUE : 0.0;
    }

    /** The reserve refill scale at {@code game}: x0.7 while ill (Rosehip does not lift it). */
    static double refillScale(InfectionState s, long game) {
        return s.illAt(game) ? INFECTION_REFILL_SCALE : 1.0;
    }

    /** The next game tick the infection changes on its own (onset, end), or -1. */
    static long nextDueGame(InfectionState s, long game) {
        if (!s.infected()) {
            return -1;
        }
        if (s.onset > game) {
            return s.onset;
        }
        return s.end > game ? s.end : game;
    }

    /** The game tick the ill flag is expected to end, or -1 when not ill. */
    static long illEnd(InfectionState s, long game) {
        return s.illAt(game) ? s.end : -1;
    }

    /** Water exhaustion owed for the illness between game ticks {@code from} and {@code to} (0.25 points a game hour). */
    static double drainExhaustion(long from, long to) {
        return to <= from ? 0.0
                : (to - from) / 1000.0 * INFECTION_DRAIN_POINTS_PER_HOUR * WATER_EXHAUSTION_PER_POINT;
    }

    /** The game tick of cramp bout {@code j} on day {@code k} of the illness (seeded; two a game day). */
    static long boutAt(InfectionState s, long k, int j) {
        long z = s.seed + 0x9E3779B97F4A7C15L * (k * INFECTION_CRAMPS_PER_DAY + j + 1);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z = z ^ (z >>> 31);
        double u = (z >>> 11) * 0x1.0p-53;
        return s.onset + k * GAME_DAY_TICKS + (long) (u * GAME_DAY_TICKS);
    }

    /** Whether a bout falls in {@code (lo, hi]} inside the illness. */
    static boolean boutBetween(InfectionState s, long lo, long hi) {
        if (hi <= lo) {
            return false;
        }
        long kFrom = Math.max(0, Math.floorDiv(lo - s.onset, GAME_DAY_TICKS));
        long kTo = Math.floorDiv(hi - s.onset, GAME_DAY_TICKS);
        for (long k = kFrom; k <= kTo; k++) {
            for (int j = 0; j < INFECTION_CRAMPS_PER_DAY; j++) {
                long t = boutAt(s, k, j);
                if (t > lo && t <= hi && t >= s.onset && t < s.end) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---- writes ----

    /**
     * Settles the infection to game tick {@code game} (a read point): pays the drain of the illness since it was last paid
     * (in batches of 100 game ticks, and at the end), fires a cramp bout whose time passed within the last game hour, and
     * at the end recovers (3 game days of immunity). Returns whether the band changed (the recovery).
     */
    static boolean settle(ServerPlayer player, BodyData d, long game) {
        InfectionState s = d.infection;
        if (!s.infected()) {
            return false;
        }
        // the drain: illness ticks in [max(onset, paidTo), min(game, end))
        long from = s.paidTo == BodyData.UNSET ? s.onset : Math.max(s.onset, s.paidTo);
        long to = Math.min(game, s.end);
        if (to > from && (to - from >= INFECTION_DRAIN_BATCH_GAME_TICKS || to >= s.end)) {
            if (player != null) {
                Physiology.environment().addWaterExhaustion(player, (float) drainExhaustion(from, to));
            }
            s.paidTo = to;
        }
        // cramps: a bout within the last game hour, not soothed; bouts older than that, or slept through, are not replayed
        if (s.illAt(game)) {
            long lo = Math.max(game - INFECTION_CRAMP_WINDOW_GAME_TICKS,
                    s.crampSeen == BodyData.UNSET ? s.onset - 1 : s.crampSeen);
            if (!s.soothedAt(game) && player != null && boutBetween(s, lo, game)) {
                player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, INFECTION_CRAMP_NAUSEA_TICKS));
                if (player.getRandom().nextDouble() < INFECTION_CRAMP_VOMIT_CHANCE) {
                    vomit(player, d, BLOOD_VOMIT_FOOD, BLOOD_VOMIT_WATER_POINTS);
                }
            }
            s.crampSeen = game;
        }
        if (s.end <= game) {
            s.recover(s.end);
            return true;
        }
        return false;
    }

    /**
     * A night of {@code shift} game ticks (pure; {@code Body.sleep}): the illness's end moves 0.5 game tick earlier per
     * game tick slept while ill, then the night passes for every stamp (the drain of the night is paid at the next read);
     * bouts during the night are spent, not replayed.
     */
    static void shiftNight(BodyData d, long shift) {
        InfectionState s = d.infection;
        long bed = d.stampGame;
        if (s.infected() && bed != BodyData.UNSET) {
            long overlap = Math.max(0, Math.min(bed + shift, s.end) - Math.max(bed, s.onset));
            s.end -= Math.round(overlap * INFECTION_SLEEP_SHORTEN);
        }
        if (s.onset != BodyData.UNSET) {
            s.onset -= shift;
            s.end -= shift;
        }
        if (s.paidTo != BodyData.UNSET) {
            s.paidTo -= shift;
        }
        if (s.immuneUntil > 0) {
            s.immuneUntil = Math.max(1, s.immuneUntil - shift);
        }
        if (s.sootheUntil > 0) {
            s.sootheUntil = Math.max(1, s.sootheUntil - shift);
        }
        if (s.infected() && bed != BodyData.UNSET) {
            s.crampSeen = bed;
        } else if (s.crampSeen != BodyData.UNSET) {
            s.crampSeen -= shift;
        }
        if (d.blood.gutStamp != BodyData.UNSET) {
            d.blood.gutStamp -= shift;
        }
    }
}
