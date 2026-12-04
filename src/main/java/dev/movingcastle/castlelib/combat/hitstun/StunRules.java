package dev.movingcastle.castlelib.combat.hitstun;

import com.google.gson.JsonObject;

/**
 * The {@code stun} block of the poise data ({@code data/castlelib/castlelib/poise/rules.json}): the constants of the
 * weapon-balance stun rule (design docs/design/combat-martial-arts.md section 4, DECIDED USER decisions.md:779 and :780).
 * The tier bases themselves are the {@code hitstun.base} map (5 / 8 / 11 / 14); everything else is here, so a balance
 * pass edits JSON. {@link #DEFAULT} equals the shipped file.
 *
 * @param firstBase     first stun = round(tier base x (firstBase + firstSlope x balance) x stun_scale)
 * @param firstSlope    see {@code firstBase}
 * @param keepBase      keep (the share each repeat hit keeps) = clamp(keepBase + keepSlope x balance, keepMin, keepMax)
 * @param keepSlope     see {@code keepBase}
 * @param keepMin       lowest keep
 * @param keepMax       highest keep
 * @param staggerBase   stagger length = round(staggerBase + staggerSlope x balance) ticks
 * @param staggerSlope  see {@code staggerBase}
 * @param rhythmCap     the first stun is at most round(rhythmCap x rhythm) (4.5)
 * @param rhythmKeepBase the keep is at most rhythmKeepBase + rhythm x rhythmKeepPer (4.5: 0.40 + rhythm / 100)
 * @param rhythmKeepPer see {@code rhythmKeepBase}
 * @param defaultBalance balance of a moveset that names none (the sword's)
 * @param bareBalance   balance of a bare-hand punch by a player (4.1)
 * @param mobRhythm     ticks between a mob's blows (vanilla's melee goal; the doc's 7.3 table is not built yet)
 * @param minRhythm     PROVISIONAL(lq-393a-min-rhythm): the shortest rhythm taken, 10 ticks = vanilla's own hit limit (4.4); without it a
 *                      bare hand (attack speed 4, rhythm 5) would cap its first stun at 3 and the doc's table row (4) and fight table fail
 */
public record StunRules(double firstBase, double firstSlope, double keepBase, double keepSlope, double keepMin, double keepMax,
                        double staggerBase, double staggerSlope, double rhythmCap, double rhythmKeepBase, double rhythmKeepPer,
                        double defaultBalance, double bareBalance, double mobRhythm, double minRhythm) {

    public static final StunRules DEFAULT = new StunRules(0.7, 0.6, 0.40, 0.40, 0.45, 0.70, 9.0, 11.0, 0.55, 0.40, 0.01,
            0.30, 0.10, 20.0, 10.0);

    /** This rule set with the keys of {@code o} applied (unknown keys ignored). */
    public StunRules merge(JsonObject o) {
        return new StunRules(num(o, "first_base", firstBase), num(o, "first_slope", firstSlope), num(o, "keep_base", keepBase),
                num(o, "keep_slope", keepSlope), num(o, "keep_min", keepMin), num(o, "keep_max", keepMax),
                num(o, "stagger_base", staggerBase), num(o, "stagger_slope", staggerSlope), num(o, "rhythm_cap", rhythmCap),
                num(o, "rhythm_keep_base", rhythmKeepBase), num(o, "rhythm_keep_per", rhythmKeepPer),
                num(o, "default_balance", defaultBalance), num(o, "bare_balance", bareBalance), num(o, "mob_rhythm", mobRhythm),
                num(o, "min_rhythm", minRhythm));
    }

    private static double num(JsonObject o, String key, double fallback) {
        return o.has(key) ? o.get(key).getAsDouble() : fallback;
    }
}
