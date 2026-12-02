package dev.movingcastle.castlelib.physiology;

import static dev.movingcastle.castlelib.physiology.PhysiologyTuning.*;

import java.util.Random;

import net.minecraft.server.level.ServerPlayer;

/**
 * Magic brews on the body (§9.5, §9.5.1; part 2c3): the stimulant fatigue mask, the per-kind brew cost and the Mana in a
 * Bottle jolt. Called by {@code physiology.consume.Consumables} at the drink; this class is the body side. Every write
 * brings the body to now first.
 */
public final class BodyStimulant {
    /** The jolt's outcomes, equal odds (§9.5): a reserve refill, a reserve drain, a surge without a threat, nothing. */
    public static final int JOLT_REFILL = 0;
    public static final int JOLT_DRAIN = 1;
    public static final int JOLT_SURGE = 2;
    public static final int JOLT_NOTHING = 3;

    private BodyStimulant() {
    }

    /**
     * Fatigue as penalties read it: the value at the mask's start while the stimulant mask runs (never more than the stored
     * value: a mask hides, it never adds), else {@code fatigue} itself.
     */
    static double shown(StimulantState s, double fatigue, long now) {
        return s.active(now) ? Math.min(fatigue, s.held) : fatigue;
    }

    /**
     * A stimulant drink: masks fatigue for {@code ticks} server ticks from now. A mask already running is lengthened (to the
     * later end) and keeps its start value; a new mask holds the fatigue as of now.
     */
    public static void mask(ServerPlayer player, int ticks) {
        if (!Physiology.applies(player) || ticks <= 0) {
            return;
        }
        BodyData d = Body.data(player);
        long now = Body.realNow(player);
        Body.crashCheck(player, d, now);
        Body.commit(player, d, Body.Env.of(player));
        if (!d.stimulant.active(now)) {
            d.stimulant.held = d.fatigue;
        }
        d.stimulant.until = Math.max(d.stimulant.until, now + ticks);
        Physiology.afterWrite(player);
    }

    /** Whether the stimulant mask runs now (false when physiology does not apply). */
    public static boolean masked(ServerPlayer player) {
        return Physiology.applies(player) && Body.data(player).stimulant.active(Body.realNow(player));
    }

    /** Server tick the stimulant mask ends, 0 when none runs. */
    public static long maskedUntil(ServerPlayer player) {
        if (!Physiology.applies(player)) {
            return 0;
        }
        StimulantState s = Body.data(player).stimulant;
        return s.active(Body.realNow(player)) ? s.until : 0;
    }

    /**
     * The stored fatigue brought to now, unmasked and without the hangover and fever floors (what shows when the mask
     * ends); 0 when physiology does not apply.
     */
    public static double underlyingFatigue(ServerPlayer player) {
        if (!Physiology.applies(player)) {
            return 0.0;
        }
        BodyData d = Body.data(player);
        return Body.advanced(d, Body.realNow(player), Body.gameNow(player), Body.Env.of(player))[4];
    }

    /**
     * A drunk brew's kind cost (§9.5.1), charged once: {@code fatigue} into the stored fatigue (hidden under a running
     * stimulant mask, shown when it ends) and {@code reserve} out of the reserve.
     */
    public static void charge(ServerPlayer player, double fatigue, double reserve) {
        if (!Physiology.applies(player) || fatigue <= 0 && reserve <= 0) {
            return;
        }
        BodyData d = Body.data(player);
        long now = Body.realNow(player);
        Body.crashCheck(player, d, now);
        Body.commit(player, d, Body.Env.of(player));
        d.fatigue = Math.min(1.0, d.fatigue + Math.max(0.0, fatigue));
        d.reserve = Math.max(0.0, d.reserve - Math.max(0.0, reserve));
        Physiology.afterWrite(player);
    }

    /**
     * The jolt of one Mana in a Bottle swig from the bottle's seed (§9.5): Botania draws its own effect with
     * {@code new Random(seed).nextInt(15)}; the body's roll is the next draw of the same generator, {@code nextInt(4)}.
     * Same seed, same jolt.
     */
    public static int joltOutcome(long seed) {
        Random r = new Random(seed);
        r.nextInt(BOTANIA_MANA_BOTTLE_ACTIONS);
        return r.nextInt(4);
    }

    /** Applies a jolt outcome ({@link #JOLT_REFILL} ... {@link #JOLT_NOTHING}). */
    public static void jolt(ServerPlayer player, int outcome) {
        if (!Physiology.applies(player)) {
            return;
        }
        if (outcome == JOLT_SURGE) {
            // the existing surge path: arms the episode, so the crash lands later (no threat, no fight flag)
            Body.surge(player, MANA_JOLT_SURGE);
            return;
        }
        if (outcome != JOLT_REFILL && outcome != JOLT_DRAIN) {
            return;
        }
        BodyData d = Body.data(player);
        long now = Body.realNow(player);
        Body.crashCheck(player, d, now);
        Body.commit(player, d, Body.Env.of(player));
        if (outcome == JOLT_REFILL) {
            double cap = Body.cap(d, d.glycogen, shown(d.stimulant, d.fatigue, now), now);
            d.reserve = Math.max(d.reserve, Math.min(cap, d.reserve + MANA_JOLT_RESERVE));
        } else {
            d.reserve = Math.max(0.0, d.reserve - MANA_JOLT_RESERVE);
        }
        Physiology.afterWrite(player);
    }

    /** The night (§9.5): begun while masked, it clears fatigue at this scale of the asleep rate; 1 otherwise. */
    static double sleepScale(BodyData d, long at) {
        return d.stimulant.active(at) ? STIMULANT_SLEEP_FATIGUE_SCALE : 1.0;
    }

    /**
     * The night passes for the mask (real stamps move back by the night, as the restoratives' do): a mask the night outlasts
     * ends; one still running after it holds no more than the fatigue the night left.
     */
    static void shiftNight(BodyData d, long shift, long at) {
        if (d.stimulant.until <= 0) {
            return;
        }
        d.stimulant.until -= shift;
        if (!d.stimulant.active(at)) {
            d.stimulant.clear();
        } else {
            d.stimulant.held = Math.min(d.stimulant.held, d.fatigue);
        }
    }
}
