package dev.movingcastle.castlelib.combat.hitstun;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import dev.movingcastle.castlelib.combat.moveset.Moveset;
import dev.movingcastle.castlelib.combat.poise.PoiseData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;

/**
 * What one weapon's balance makes of a hit's stun and stagger (design docs/design/combat-martial-arts.md section 4,
 * DECIDED USER decisions.md:779, :780). Resolved once per moveset per data load ({@link #of}); a landed hit then does one map
 * lookup and a few multiplications. The weapon that lands the hit decides.
 * <ul>
 * <li>first stun = min(round(tier base x (0.7 + 0.6 x balance) x stun_scale), round(0.55 x rhythm));</li>
 * <li>stun at chain step n = round(first x stun_resist x keep^n), below {@code braced_below} braced (no stun);</li>
 * <li>stagger at chain step m = round(stagger x keep^m), below {@code chain_shrug_below} a shrug;</li>
 * <li>keep = min(clamp(0.40 + 0.40 x balance, 0.45, 0.70), 0.40 + rhythm / 100);</li>
 * <li>rhythm = 20 / the attacker's attack speed at the hit (a mob: {@code mob_rhythm}, 20).</li>
 * </ul>
 * A hit with no profile (a mob without a weapon moveset, a projectile, a spell) keeps the tier path: base x regression^n.
 *
 * @param balance   0 (the weight in the hand) to 1 (the weight at the striking point), design 4.1
 * @param stunScale the moveset's dial on the first stun (default 1)
 * @param keepByWeight the keep by weight alone, before the rhythm bound
 * @param stagger   the first stagger's length in ticks
 */
public record StunProfile(double balance, double stunScale, double keepByWeight, int stagger) {

    /** Per moveset id; cleared on every moveset or poise-rules publish. */
    private static final Map<ResourceLocation, StunProfile> CACHE = new ConcurrentHashMap<>();

    /** The profile of a loaded moveset, cached until the next data load. */
    public static StunProfile of(Moveset moveset) {
        return CACHE.computeIfAbsent(moveset.id(), id -> compute(moveset, PoiseData.stunRules()));
    }

    /** Drops every cached profile (the movesets or the rules were published). */
    public static void clear() {
        CACHE.clear();
    }

    /** The pure computation (no cache): the profile of {@code moveset} under {@code rules}. */
    public static StunProfile compute(Moveset moveset, StunRules rules) {
        return of(moveset.balance().orElse(rules.defaultBalance()), moveset.stunScale().orElse(1.0), rules);
    }

    /** The profile of a weapon of {@code balance} with a stun dial. */
    public static StunProfile of(double balance, double stunScale, StunRules r) {
        double b = Math.max(0.0, Math.min(1.0, balance));
        double keep = Math.max(r.keepMin(), Math.min(r.keepMax(), r.keepBase() + r.keepSlope() * b));
        int stagger = (int) Math.round(r.staggerBase() + r.staggerSlope() * b);
        return new StunProfile(b, stunScale, keep, stagger);
    }

    /** The profile of a bare-hand punch (design 4.1: balance 0.10). */
    public static StunProfile bareHand() {
        StunRules r = PoiseData.stunRules();
        return CACHE.computeIfAbsent(BARE, id -> of(r.bareBalance(), 1.0, r));
    }

    private static final ResourceLocation BARE = ResourceLocation.fromNamespaceAndPath("castlelib", "bare_hand");

    /** Ticks between this attacker's full blows: 20 / attack speed for a player, {@code mob_rhythm} for anything else. */
    public static double rhythmOf(@Nullable LivingEntity attacker, StunRules r) {
        if (attacker instanceof Player player) {
            double speed = player.getAttributeValue(Attributes.ATTACK_SPEED);
            if (speed > 0.0) {
                return Math.max(r.minRhythm(), 20.0 / speed); // PROVISIONAL(lq-393a-min-rhythm)
            }
        }
        return r.mobRhythm();
    }

    /** The first stun of a hit whose tier base is {@code base}: the weight's value, then the rhythm cap (design 4.2, 4.5). */
    public int firstStun(StunRules r, int base, double rhythm) {
        int first = (int) Math.round(base * (r.firstBase() + r.firstSlope() * balance) * stunScale);
        int cap = (int) Math.round(r.rhythmCap() * rhythm);
        return Math.min(first, cap);
    }

    /** The share each repeat hit keeps: the weight's, bounded by the rhythm (design 4.5). */
    public double keep(StunRules r, double rhythm) {
        return Math.min(keepByWeight, r.rhythmKeepBase() + rhythm * r.rhythmKeepPer());
    }

    /**
     * The stun at chain step {@code n}: {@code round(first x victimMult x keep^n)}, or 0 when below {@code bracedBelow}.
     * {@code base} is the tier's base ticks ({@code hitstun.base}).
     */
    public int stunTicks(StunRules r, int base, double victimMult, int n, double rhythm, int bracedBelow) {
        double first = firstStun(r, base, rhythm) * victimMult;
        long t = Math.round(first * Math.pow(keep(r, rhythm), n));
        return t < bracedBelow ? 0 : (int) Math.min(Integer.MAX_VALUE, t);
    }

    /** The stagger length before the shrug floor at chain step {@code m}: {@code round(stagger x keep^m)}. */
    public int staggerLength(StunRules r, int m, double rhythm) {
        return (int) Math.round(stagger * Math.pow(keep(r, rhythm), Math.max(0, m)));
    }
}
