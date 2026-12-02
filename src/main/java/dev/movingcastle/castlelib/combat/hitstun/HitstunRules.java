package dev.movingcastle.castlelib.combat.hitstun;

import java.util.EnumMap;
import java.util.Map;

import com.google.gson.JsonObject;
import com.leclowndu93150.thaumaturge.api.spell.CastStyle;

/**
 * The {@code hitstun} block of the poise data ({@code data/castlelib/castlelib/poise/rules.json}; later files in id order
 * override single keys). {@link #DEFAULT} equals the shipped file. Numbers: answers H-1..H-6 ({@code USER} 2026-12-01)
 * where the user chose them, {@code GUESS} (council) for the rest.
 *
 * @param enabled                 hitstun on at all
 * @param base                    base stun ticks per tier (H-5: 8 / 12 / 16 / 20, tick 0)
 * @param share                   poise share per tier (GUESS: 0.6 / 1.0 / 1.6 / 2.2, tick 0.25)
 * @param shareRelativeToMoveset  PROVISIONAL(P6-share): a moveset that names {@code poise_damage} keeps it for its own
 *                                normal tier; an attack kind's tier scales it by share(kind) / share(normal). Off: every
 *                                hit's poise damage is multiplied by share(tier)
 * @param regression              stun = round(base x regression^n) (H-1: 0.6)
 * @param bracedBelow             a stun shorter than this is braced: no stun, damage and poise land (3)
 * @param chainReset              ticks after the last hit taken that reset the chain (H-2: 30)
 * @param heavyAfterHeavyExtra    extra chain steps a heavy after a heavy skips (H-6: 1, so the chain counts n+2)
 * @param breakAfterBreakStuns    false: a break after a break is poise only (H-6)
 * @param staggerImmunity         flinch-only immunity after a stagger ends (H-4: 40; x the entry's grace_mult)
 * @param bandMedium              hits without a moveset or tag tier: raw damage at least this is medium (GUESS 5)
 * @param bandHeavy               ... heavy (GUESS 9)
 * @param bandBreak               ... break (GUESS 15)
 * @param spellInstant            tier of an instant spell's hit (medium)
 * @param spellCharged            tier of a charged spell's hit (heavy)
 * @param spellChanneled          tier of a channel pulse (tick)
 * @param dodgeStunSlack          the server accepts a dodge this many ticks before the stun ends (GUESS 2, latency)
 * @param perfectDodgeTicks       a hit negated in the first this many i-frame ticks is a perfect dodge (3)
 * @param perfectDodgeSlack       server slack added to that (GUESS 2, latency)
 * @param perfectDodgeCooldown    the dodge cooldown after a perfect dodge, ticks from the negated hit (8)
 */
public record HitstunRules(boolean enabled, Map<HitTier, Integer> base, Map<HitTier, Double> share,
                           boolean shareRelativeToMoveset, double regression, int bracedBelow, int chainReset,
                           int heavyAfterHeavyExtra, boolean breakAfterBreakStuns, int staggerImmunity,
                           double bandMedium, double bandHeavy, double bandBreak,
                           HitTier spellInstant, HitTier spellCharged, HitTier spellChanneled,
                           int dodgeStunSlack, int perfectDodgeTicks, int perfectDodgeSlack, int perfectDodgeCooldown) {

    /** PROVISIONAL(P6-share): whether a moveset's own poise_damage is its normal tier's value (see the record doc). */
    public static final boolean SHARE_RELATIVE_TO_MOVESET = true;

    public static final HitstunRules DEFAULT = new HitstunRules(true,
            tiers(8, 12, 16, 20, 0), shares(0.6, 1.0, 1.6, 2.2, 0.25),
            SHARE_RELATIVE_TO_MOVESET, 0.6, 3, 30, 1, false, 40,
            5.0, 9.0, 15.0,
            HitTier.MEDIUM, HitTier.HEAVY, HitTier.TICK,
            2, 3, 2, 8);

    public HitstunRules {
        base = Map.copyOf(base);
        share = Map.copyOf(share);
    }

    private static Map<HitTier, Integer> tiers(int light, int medium, int heavy, int brk, int tick) {
        Map<HitTier, Integer> m = new EnumMap<>(HitTier.class);
        m.put(HitTier.LIGHT, light);
        m.put(HitTier.MEDIUM, medium);
        m.put(HitTier.HEAVY, heavy);
        m.put(HitTier.BREAK, brk);
        m.put(HitTier.TICK, tick);
        return m;
    }

    private static Map<HitTier, Double> shares(double light, double medium, double heavy, double brk, double tick) {
        Map<HitTier, Double> m = new EnumMap<>(HitTier.class);
        m.put(HitTier.LIGHT, light);
        m.put(HitTier.MEDIUM, medium);
        m.put(HitTier.HEAVY, heavy);
        m.put(HitTier.BREAK, brk);
        m.put(HitTier.TICK, tick);
        return m;
    }

    /** Base stun ticks of {@code tier}. */
    public int base(HitTier tier) {
        return base.getOrDefault(tier, 0);
    }

    /** Poise share of {@code tier}. */
    public double share(HitTier tier) {
        return share.getOrDefault(tier, 1.0);
    }

    /** The tier of a hit with no moveset or tag tier, by its raw damage (before invulnerability and armour). */
    public HitTier byDamage(double raw) {
        if (raw >= bandBreak) {
            return HitTier.BREAK;
        }
        if (raw >= bandHeavy) {
            return HitTier.HEAVY;
        }
        return raw >= bandMedium ? HitTier.MEDIUM : HitTier.LIGHT;
    }

    /** The tier of a spell hit by cast style. */
    public HitTier spell(CastStyle style) {
        return switch (style) {
            case INSTANT -> spellInstant;
            case CHARGED -> spellCharged;
            case CHANNELED -> spellChanneled;
        };
    }

    /**
     * The stun of a hit at chain step {@code n} with base {@code base} (already x the entity's stun_resist):
     * round(base x regression^n), or 0 when below {@link #bracedBelow} (braced).
     */
    public int stunTicks(double base, int n) {
        long t = Math.round(base * Math.pow(regression, n));
        return t < bracedBelow ? 0 : (int) Math.min(Integer.MAX_VALUE, t);
    }

    /** This rule set with the keys of {@code o} applied (unknown keys ignored). */
    public HitstunRules merge(JsonObject o) {
        Map<HitTier, Integer> b = new EnumMap<>(HitTier.class);
        b.putAll(base);
        if (o.has("base")) {
            JsonObject bo = o.getAsJsonObject("base");
            for (HitTier t : HitTier.values()) {
                if (bo.has(t.id())) {
                    b.put(t, Math.max(0, bo.get(t.id()).getAsInt()));
                }
            }
        }
        Map<HitTier, Double> s = new EnumMap<>(HitTier.class);
        s.putAll(share);
        if (o.has("poise_share")) {
            JsonObject so = o.getAsJsonObject("poise_share");
            for (HitTier t : HitTier.values()) {
                if (so.has(t.id())) {
                    s.put(t, Math.max(0.0, so.get(t.id()).getAsDouble()));
                }
            }
        }
        JsonObject bands = o.has("damage_bands") ? o.getAsJsonObject("damage_bands") : new JsonObject();
        JsonObject spells = o.has("spell") ? o.getAsJsonObject("spell") : new JsonObject();
        return new HitstunRules(flag(o, "enabled", enabled), b, s,
                flag(o, "share_relative_to_moveset", shareRelativeToMoveset),
                num(o, "regression", regression), (int) num(o, "braced_below", bracedBelow),
                (int) num(o, "chain_reset", chainReset), (int) num(o, "heavy_after_heavy_extra", heavyAfterHeavyExtra),
                flag(o, "break_after_break_stuns", breakAfterBreakStuns), (int) num(o, "stagger_immunity", staggerImmunity),
                num(bands, "medium", bandMedium), num(bands, "heavy", bandHeavy), num(bands, "break", bandBreak),
                tier(spells, "instant", spellInstant), tier(spells, "charged", spellCharged),
                tier(spells, "channeled", spellChanneled),
                (int) num(o, "dodge_stun_slack", dodgeStunSlack), (int) num(o, "perfect_dodge_ticks", perfectDodgeTicks),
                (int) num(o, "perfect_dodge_slack", perfectDodgeSlack),
                (int) num(o, "perfect_dodge_cooldown", perfectDodgeCooldown));
    }

    private static boolean flag(JsonObject o, String key, boolean fallback) {
        return o.has(key) ? o.get(key).getAsBoolean() : fallback;
    }

    private static double num(JsonObject o, String key, double fallback) {
        return o.has(key) ? o.get(key).getAsDouble() : fallback;
    }

    private static HitTier tier(JsonObject o, String key, HitTier fallback) {
        if (!o.has(key)) {
            return fallback;
        }
        HitTier t = HitTier.byId(o.get(key).getAsString());
        if (t == null) {
            throw new IllegalArgumentException("unknown hit tier " + o.get(key));
        }
        return t;
    }
}
