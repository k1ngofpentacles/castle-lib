package dev.movingcastle.castlelib.physiology;

import static dev.movingcastle.castlelib.physiology.PhysiologyTuning.*;

import java.util.List;

import dev.movingcastle.castlelib.physiology.modifier.ModifierRow;
import dev.movingcastle.castlelib.physiology.modifier.RowAtDegree;
import dev.movingcastle.castlelib.physiology.restore.RestoreVerb;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;

/**
 * The restorative verbs on the body (part 2d; design §7.2, §7.2a). Called by {@code physiology.restore.Restoratives}, which
 * owns the rows and the public verbs; this class is the body side (it reaches the saved fields). Every call brings the body
 * to now first, so the verbs act on current values. None touches health (§7.2 rule 4).
 */
public final class BodyRestore {
    /** The refusal line's lang key (§7.2a: "The body will take no more steeping."). */
    public static final String STEEPED_KEY = "castlelib.physiology.steeped";

    private BodyRestore() {
    }

    /**
     * A brew (§7.2a): refused when {@code lees + load > 1} (USER L-1; the action-bar line, false, nothing changes); otherwise the verbs at efficacy
     * {@code clamp01(share) x (1 - lees)}, then the Lees + {@code load} (cap 1) and fatigue + 0.05; true. True with no
     * effect when physiology does not apply (off, or a machine's fake player): nothing refuses then.
     */
    public static boolean brew(ServerPlayer player, List<RestoreVerb> verbs, double share, double load) {
        if (!Physiology.applies(player)) {
            return true;
        }
        BodyData d = Body.data(player);
        long now = Body.realNow(player);
        Body.crashCheck(player, d, now);
        Body.Env env = Body.Env.of(player);
        Body.commit(player, d, env);
        // USER(L-1): refused when the load would take the Lees past their capacity (was: refused only at Lees >= 1.0);
        // a refused brew changes nothing (no efficacy, no load, no fatigue)
        if (d.lees + Math.max(0.0, load) > LEES_CAPACITY + 1e-9) {
            player.displayClientMessage(Component.translatable(STEEPED_KEY), true);
            return false;
        }
        double efficacy = BodyMath.clamp01(share) * (1.0 - BodyMath.clamp01(d.lees));
        applyVerbs(player, d, verbs, efficacy, now);
        d.lees = Math.min(1.0, d.lees + Math.max(0.0, load));
        d.fatigue = Math.min(1.0, d.fatigue + BREW_FATIGUE);
        Physiology.afterWrite(player);
        return true;
    }

    /** The verbs at {@code efficacy} with no Lees and no brew fatigue (item, effect and area rows). */
    public static void apply(ServerPlayer player, List<RestoreVerb> verbs, double efficacy) {
        if (!Physiology.applies(player)) {
            return;
        }
        BodyData d = Body.data(player);
        long now = Body.realNow(player);
        Body.crashCheck(player, d, now);
        Body.commit(player, d, Body.Env.of(player));
        applyVerbs(player, d, verbs, BodyMath.clamp01(efficacy), now);
        Physiology.afterWrite(player);
    }

    /** The Lees brought to now (0 when physiology does not apply). */
    public static double lees(ServerPlayer player) {
        return Body.read(player).lees();
    }

    static void applyVerbs(ServerPlayer player, BodyData d, List<RestoreVerb> verbs, double e, long now) {
        for (RestoreVerb verb : verbs) {
            switch (verb) {
                case RestoreVerb.Timed t -> {
                    if (e > 0) {
                        // step 3: a timed BODY source, the row at degree = efficacy (1 + (m - 1) e, as 2d)
                        d.modifiers.putTimed(List.of(new RowAtDegree(new ModifierRow(t.stat(), t.multiplier()), e)),
                                now, now + t.ticks());
                    }
                }
                case RestoreVerb.Refill r -> {
                    if (r.what() == RestoreVerb.Pool.RESERVE) {
                        double cap = Body.cap(d, d.glycogen, BodyStimulant.shown(d.stimulant, d.fatigue, now), now);
                        d.reserve = Math.max(d.reserve, Math.min(cap, d.reserve + r.amount() * e));
                    } else {
                        d.glycogen = Math.min(1.0, d.glycogen + r.amount() * e);
                    }
                }
                case RestoreVerb.Crash c -> crash(player, d, c.end() ? 0.0 : c.scale(), e, now);
                case RestoreVerb.ClearTremor ignored -> {
                    if (e > 0) {
                        d.tremorUntil = 0;
                    }
                }
                case RestoreVerb.Borrow b -> {
                    double hide = d.fatigue * e;
                    if (hide > 0) {
                        d.fatigue -= hide;
                        d.borrowDebt += hide * b.returnScale();
                        d.borrowUntil = Math.max(d.borrowUntil, now + b.ticks());
                    }
                }
                case RestoreVerb.LeesLoad l -> d.lees = Math.min(1.0, d.lees + l.amount());
                case RestoreVerb.Fatigue f -> d.fatigue = Math.min(1.0, d.fatigue + f.amount());
                case RestoreVerb.SootheInfection s -> {
                    if (e > 0) {
                        BodyBlood.soothe(d, Body.gameNow(player), Math.round(s.days() * GAME_DAY_TICKS));
                    }
                }
            }
        }
    }

    /** A running crash's remaining time x {@code 1 - (1 - scale) x e}; under a tick left, it ends now. */
    private static void crash(ServerPlayer player, BodyData d, double scale, double e, long now) {
        if (d.crashUntil <= now) {
            return;
        }
        double k = 1.0 - (1.0 - scale) * e;
        double left = (d.crashUntil - now) * k;
        if (left < 1.0) {
            d.crashUntil = 0;
            d.tremorUntil = 0;
            NeoForge.EVENT_BUS.post(new CrashEvent.End(player));
        } else {
            d.crashUntil = now + (long) Math.ceil(left);
            d.tremorUntil = Math.min(d.tremorUntil, d.crashUntil);
        }
    }
}
