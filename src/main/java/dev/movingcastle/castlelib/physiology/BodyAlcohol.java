package dev.movingcastle.castlelib.physiology;

import static dev.movingcastle.castlelib.physiology.PhysiologyTuning.*;

import dev.movingcastle.castlelib.physiology.consume.AlcoholMath;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodData;

/**
 * Alcohol on the body (§9.3, part 2c1): the body side of a drink, the lazy events (vomiting, the hangover's start and end),
 * diuresis through the water seam, and the state multipliers the band applies. Nothing ticks: the curve is closed-form
 * ({@link AlcoholMath}) from {@link AlcoholState#ethStamp}, settled at the read points (the crash check) and re-based at
 * every write ({@code Body.commit}); the next change goes into {@link BodyClock}'s due queue. Game clock. Server thread.
 */
public final class BodyAlcohol {
    /** The refusal line (§9.3: a drink that would pass 0.25 is refused with a retch cue). */
    public static final String RETCH_KEY = "castlelib.physiology.retch";
    /** The vomiting line (§9.3). */
    public static final String VOMIT_KEY = "castlelib.physiology.vomit";
    /** Consumption band byte: bits 0-2 the band (0 none, 1-4 at 0.02 / 0.05 / 0.08 / 0.15), bit 3 the hangover. */
    public static final int HANGOVER_BIT = 0x08;

    private BodyAlcohol() {
    }

    // ---- the drink ----

    /**
     * A drink of {@code grams} ethanol: brings the body to now (the curve re-bases), then refuses when the new curve's peak
     * would pass {@link PhysiologyTuning#BAC_REFUSE} (the retch line on the action bar, nothing changes, false); otherwise
     * the grams join the gut, the absorption half-time is set from the saturation now (doubled when fed), and true.
     * True with no effect when physiology does not apply.
     */
    public static boolean drink(ServerPlayer player, double grams) {
        if (!Physiology.applies(player) || !(grams > 0)) {
            return true;
        }
        BodyData d = Body.data(player);
        long now = Body.realNow(player);
        Body.crashCheck(player, d, now);
        Body.commit(player, d, Body.Env.of(player));
        long game = Body.gameNow(player);
        AlcoholState a = d.alcohol;
        double t = a.active() ? Math.max(0, game - a.ethStamp) : 0;
        double bacNow = a.active() ? AlcoholMath.bac(a.bac0, a.gutEthG, a.absHalf, t) : 0.0;
        double gutNow = a.active() ? AlcoholMath.gut(a.gutEthG, a.absHalf, t) : 0.0;
        double half = absorptionHalf(player.getFoodData().getSaturationLevel());
        double gut = gutNow + grams;
        if (AlcoholMath.peak(bacNow, gut, half) > BAC_REFUSE + 1e-9) {
            player.displayClientMessage(Component.translatable(RETCH_KEY), true);
            return false;
        }
        if (a.riseStamp == BodyData.UNSET || game - a.riseStamp > ALCOHOL_VOMIT_WINDOW_GAME_TICKS) {
            a.riseFrom = bacNow;
            a.riseStamp = game;
        }
        a.bacPeak = Math.max(a.bacPeak, bacNow);
        a.bac0 = bacNow;
        a.gutEthG = gut;
        a.absHalf = half;
        a.ethStamp = game;
        Physiology.afterWrite(player);
        return true;
    }

    /** The absorption half-time for a vanilla saturation level (§9.3: doubled at high saturation). */
    public static double absorptionHalf(double saturation) {
        return saturation >= ALCOHOL_FED_SATURATION ? ALCOHOL_ABS_HALF_GAME_TICKS * ALCOHOL_FED_HALF_SCALE
                : ALCOHOL_ABS_HALF_GAME_TICKS;
    }

    // ---- reads (pure on the state) ----

    /** BAC at game tick {@code game} (0 when sober). */
    static double bacAt(AlcoholState a, long game) {
        if (!a.active()) {
            return 0.0;
        }
        return AlcoholMath.bac(a.bac0, a.gutEthG, a.absHalf, Math.max(0, game - a.ethStamp));
    }

    static boolean hangover(AlcoholState a, long game) {
        return a.hangoverUntil > game;
    }

    /** Game ticks inside {@code [from, to]} with BAC above 0 (the starving glycogen rate): from {@code from} to the zero. */
    static double drunkTicks(AlcoholState a, long from, long to) {
        if (!a.active() || to <= from) {
            return 0.0;
        }
        double zero = a.ethStamp + AlcoholMath.zeroTime(a.bac0, a.gutEthG, a.absHalf);
        return Math.max(0.0, Math.min(to, zero) - from);
    }

    /** The game tick the curve reaches 0, or UNSET when sober. */
    static long zeroAt(AlcoholState a) {
        if (!a.active()) {
            return BodyData.UNSET;
        }
        return a.ethStamp + (long) Math.ceil(AlcoholMath.zeroTime(a.bac0, a.gutEthG, a.absHalf));
    }

    /**
     * The game tick vomiting comes due: the curve reaches {@code max(0.15, riseFrom + 0.10)} inside the game hour from
     * {@code riseStamp}; UNSET when it does not.
     */
    static long vomitAt(AlcoholState a) {
        if (!a.active() || a.riseStamp == BodyData.UNSET) {
            return BodyData.UNSET;
        }
        double level = Math.max(BAC_BAND_BALANCE, a.riseFrom + ALCOHOL_VOMIT_RISE);
        double up = AlcoholMath.upTime(a.bac0, a.gutEthG, a.absHalf, level);
        if (up < 0) {
            return BodyData.UNSET;
        }
        long at = a.ethStamp + (long) Math.ceil(up);
        return at > a.riseStamp + ALCOHOL_VOMIT_WINDOW_GAME_TICKS ? BodyData.UNSET : at;
    }

    /** The next game tick something changes on its own (vomiting, a band crossing, the zero, the hangover end), or -1. */
    static long nextDueGame(AlcoholState a, long game) {
        long due = Long.MAX_VALUE;
        if (a.active()) {
            long v = vomitAt(a);
            if (v != BodyData.UNSET) {
                due = Math.min(due, v);
            }
            double t = Math.max(0, game - a.ethStamp);
            double next = AlcoholMath.nextChange(a.bac0, a.gutEthG, a.absHalf, t);
            if (next >= 0) {
                due = Math.min(due, a.ethStamp + (long) Math.ceil(next));
            }
        }
        if (a.hangoverUntil > 0) {
            due = Math.min(due, a.hangoverUntil);
        }
        return due == Long.MAX_VALUE ? -1 : due;
    }

    /** The game tick the current consumption band is expected to end (the next band change, else the hangover's end), or -1. */
    static long bandEnd(AlcoholState a, long game) {
        if (a.active()) {
            double next = AlcoholMath.nextChange(a.bac0, a.gutEthG, a.absHalf, Math.max(0, game - a.ethStamp));
            if (next >= 0) {
                return a.ethStamp + (long) Math.ceil(next);
            }
        }
        return a.hangoverUntil > game ? a.hangoverUntil : -1;
    }

    /** The consumption band byte. */
    public static int consumeByte(double bac, boolean hangover) {
        return AlcoholMath.band(bac) | (hangover ? HANGOVER_BIT : 0);
    }

    // ---- the state multipliers (§9.3 table; applied where the reserve penalties apply) ----

    /** Effective reserve under the analgesic mask: {@code max(eff, 0.15)} at 0.02 and over (stacks with adrenaline by max). */
    public static double analgesic(double eff, double bac) {
        return bac >= BAC_BAND_ANALGESIC ? Math.max(eff, ALCOHOL_ANALGESIC_FLOOR) : eff;
    }

    /** The cold read one band colder at 0.02 and over, while already cold (core steps under 0). */
    public static int coldSteps(int coreSteps, double bac) {
        return bac >= BAC_BAND_ANALGESIC && coreSteps < 0 ? coreSteps - 1 : coreSteps;
    }

    /** Block and bash window: x0.9 at 0.05 and over. */
    public static double windowScale(double bac) {
        return bac >= BAC_BAND_JUDGMENT ? ALCOHOL_WINDOW_SCALE : 1.0;
    }

    /** Dodge i-frames: x0.85 at 0.08 and over. */
    public static double iframeScale(double bac) {
        return bac >= BAC_BAND_COORDINATION ? ALCOHOL_IFRAME_SCALE : 1.0;
    }

    /** Swing damage: x0.95 at 0.08 and over. */
    public static double swingScale(double bac) {
        return bac >= BAC_BAND_COORDINATION ? ALCOHOL_SWING_SCALE : 1.0;
    }

    // ---- writes ----

    /**
     * Settles the curve to game tick {@code game}: the hangover's end, vomiting that came due, the zero (the hangover starts
     * after a peak of 0.05 or more), and with {@code rebase} the curve moved to now (paying the diuresis of what was
     * absorbed). Returns whether something the band shows changed (vomiting, a hangover start or end).
     */
    static boolean settle(ServerPlayer player, BodyData d, long game, boolean rebase) {
        AlcoholState a = d.alcohol;
        boolean changed = false;
        if (a.hangoverUntil != 0 && a.hangoverUntil <= game) {
            a.hangoverUntil = 0;
            a.hangoverSize = 0;
            changed = true;
        }
        if (!a.active()) {
            if (a.ethStamp != BodyData.UNSET) {
                a.sober();
            }
            return changed;
        }
        long v = vomitAt(a);
        if (v != BodyData.UNSET && v <= game) {
            moveTo(player, a, v);
            a.gutEthG = 0.0;
            a.riseStamp = BodyData.UNSET;
            if (player != null) {
                FoodData food = player.getFoodData();
                food.setFoodLevel(Math.max(0, food.getFoodLevel() - ALCOHOL_VOMIT_FOOD));
                Physiology.environment().addWaterExhaustion(player,
                        (float) (ALCOHOL_VOMIT_WATER_POINTS * WATER_EXHAUSTION_PER_POINT));
                player.displayClientMessage(Component.translatable(VOMIT_KEY), true);
            }
            changed = true;
        }
        long z = zeroAt(a);
        if (z <= game) {
            moveTo(player, a, z);
            long length = AlcoholMath.hangoverTicks(a.bacPeak);
            if (length > 0 && z + length > game) {
                a.hangoverUntil = Math.max(a.hangoverUntil, z + length);
                a.hangoverSize = Math.max(a.hangoverSize, (double) length / GAME_DAY_TICKS);
            }
            a.sober();
            changed = true;
        } else if (rebase) {
            moveTo(player, a, game);
        }
        return changed;
    }

    /** Moves the curve's stamp to {@code at}: tracks the peak reached, pays the diuresis of the grams absorbed. */
    private static void moveTo(ServerPlayer player, AlcoholState a, long at) {
        if (at <= a.ethStamp) {
            return;
        }
        double t = at - a.ethStamp;
        double tp = AlcoholMath.peakTime(a.bac0, a.gutEthG, a.absHalf);
        a.bacPeak = Math.max(a.bacPeak, AlcoholMath.bac(a.bac0, a.gutEthG, a.absHalf, Math.min(t, tp)));
        double gut = AlcoholMath.gut(a.gutEthG, a.absHalf, t);
        double bac = AlcoholMath.bac(a.bac0, a.gutEthG, a.absHalf, t);
        if (player != null) {
            double exhaustion = AlcoholMath.diuresisExhaustion(a.gutEthG - gut, Physiology.environment().water(player));
            if (exhaustion > 0) {
                Physiology.environment().addWaterExhaustion(player, (float) exhaustion);
            }
        }
        a.bac0 = bac;
        a.gutEthG = gut;
        a.ethStamp = at;
    }

    /** A night of {@code shift} game ticks passes for the curve and the hangover (pure; {@code Body.sleep}). */
    static void shiftNight(AlcoholState a, long shift) {
        if (a.ethStamp != BodyData.UNSET) {
            a.ethStamp -= shift;
        }
        if (a.riseStamp != BodyData.UNSET) {
            a.riseStamp -= shift;
        }
        if (a.hangoverUntil > 0) {
            a.hangoverUntil = Math.max(1, a.hangoverUntil - shift);
        }
    }
}
