package dev.movingcastle.castlelib.combat;

import java.util.Objects;
import java.util.function.ToDoubleBiFunction;
import java.util.function.ToDoubleFunction;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * The combat core's hook points (design: docs/design/castle-lib-combat.md section 1). Every scaling the body state will
 * change goes through one of these functions; the defaults are neutral (1.0 or the base value), so the combat parts work
 * before physiology exists. Physiology (docs/design/castle-lib-physiology.md sections 3.3 and 6.3) replaces them; no
 * combat part changes then. Damage taken is never scaled here (card B2h).
 * <p>
 * Parts set the cross-part hooks at common setup: part 3 (movesets) sets {@link #setPoiseDamage}, part 2 (poise) sets
 * {@link #setPoiseHit}. All reads are on the server thread; the fields are volatile so a late set is seen.
 */
public final class CombatHooks {
    /** Receives poise damage: (target, amount, attacker or null). Part 2 sets it; until then a hit costs no poise. */
    @FunctionalInterface
    public interface PoiseHit {
        void hit(LivingEntity target, double amount, LivingEntity attacker);
    }

    private static volatile ToDoubleFunction<LivingEntity> windowScale = e -> 1.0;
    private static volatile ToDoubleFunction<LivingEntity> iframeScale = e -> 1.0;
    private static volatile ToDoubleFunction<LivingEntity> cooldownScale = e -> 1.0;
    private static volatile ToDoubleFunction<LivingEntity> poiseMax = CombatHooks::defaultPoiseMax;
    private static volatile ToDoubleFunction<LivingEntity> poiseRegainScale = e -> 1.0;
    private static volatile ToDoubleBiFunction<LivingEntity, ItemStack> poiseDamage = CombatHooks::defaultPoiseDamage;
    private static volatile PoiseHit poiseHit = (target, amount, attacker) -> { };
    private static volatile ToDoubleBiFunction<LivingEntity, Double> staggeredRangedSpread = (e, degrees) -> degrees;
    private static volatile ToDoubleFunction<LivingEntity> attackRechargeScale = e -> 1.0;
    private static volatile ToDoubleFunction<LivingEntity> meleeDamageScale = e -> 1.0;
    private static volatile ToDoubleFunction<LivingEntity> drawTimeScale = e -> 1.0;

    private static volatile ToDoubleFunction<LivingEntity> windupScale = e -> 1.0;

    /** Ceiling of {@link #windupScale} (lq-344 S3a; PROVISIONAL(strike-windup-scale): a GUESS, the brief names 1.0 to 1.3). */
    public static final double WINDUP_SCALE_CEILING = 1.3;

    /** Floor of {@link #attackRechargeScale} (physiology §6.3). */
    public static final double ATTACK_RECHARGE_FLOOR = 0.7;
    /** Floor of {@link #meleeDamageScale} (physiology §6.3). */
    public static final double MELEE_DAMAGE_FLOOR = 0.7;
    /** Ceiling of {@link #drawTimeScale} (physiology §6.3). */
    public static final double DRAW_TIME_CEILING = 1.3;

    /** Player poise before physiology (GUESS, card C-1). */
    public static final double PLAYER_POISE = 30.0;
    /** Poise damage per point of attack damage before a moveset names one (GUESS, card C-1). */
    public static final double POISE_PER_DAMAGE = 1.5;

    private CombatHooks() {
    }

    /** Parry, bash and riposte window length multiplier (physiology section 3.3: 0.5 + 0.5 x eff). */
    public static double windowScale(LivingEntity e) {
        return windowScale.applyAsDouble(e);
    }

    /** Dodge i-frame multiplier (section 3.3: 0.4 + 0.6 x eff). The dodge itself always happens. */
    public static double iframeScale(LivingEntity e) {
        return iframeScale.applyAsDouble(e);
    }

    /** Skill cooldown multiplier, 1.0 to 1.5 (section 6.3). */
    public static double cooldownScale(LivingEntity e) {
        return cooldownScale.applyAsDouble(e);
    }

    /** Poise maximum (section 3.3: scales with glycogen for players). */
    public static double poiseMax(LivingEntity e) {
        return poiseMax.applyAsDouble(e);
    }

    /** Poise regain multiplier (section 3.3: regain with reserve). */
    public static double poiseRegainScale(LivingEntity e) {
        return poiseRegainScale.applyAsDouble(e);
    }

    /** Poise damage of a hit by {@code attacker} with {@code stack} (the moveset's value once part 3 sets it). */
    public static double poiseDamage(LivingEntity attacker, ItemStack stack) {
        return poiseDamage.applyAsDouble(attacker, stack);
    }

    /** Deals poise damage (part 2's implementation once set; a no-op before). */
    public static void poiseHit(LivingEntity target, double amount, LivingEntity attacker) {
        poiseHit.hit(target, amount, attacker);
    }

    /**
     * Spread in degrees of a crossbow shot by a staggered shooter (S-8): the data's {@code staggered_ranged_spread}
     * passed through the hook (identity by default; the second tenancy school's training lowers it), clamped at 0 and
     * nothing higher. Read once per staggered shot, on the server.
     */
    public static double staggeredRangedSpread(LivingEntity shooter, double dataDegrees) {
        return Math.max(0.0, staggeredRangedSpread.applyAsDouble(shooter, dataDegrees));
    }

    /**
     * Attack-speed (strength recharge) multiplier, clamped to [{@link #ATTACK_RECHARGE_FLOOR}, 1]. Applied as the transient
     * attack-speed modifier {@code castlelib:physiology_attack_speed}, refreshed at action time ({@link CombatHookEvents}).
     */
    public static double attackRechargeScale(LivingEntity e) {
        return Math.max(ATTACK_RECHARGE_FLOOR, Math.min(1.0, attackRechargeScale.applyAsDouble(e)));
    }

    /** Melee damage dealt multiplier (attacker side), clamped to [{@link #MELEE_DAMAGE_FLOOR}, 1]. Damage taken is never scaled. */
    public static double meleeDamageScale(LivingEntity e) {
        return Math.max(MELEE_DAMAGE_FLOOR, Math.min(1.0, meleeDamageScale.applyAsDouble(e)));
    }

    private record PreSwing(long tick, double scale) {
    }

    private static final java.util.Map<java.util.UUID, PreSwing> PRE_SWING = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * PROVISIONAL(physiology-cost-after-hit): user, 2026-12-11, "Charge the cost after the hit": the swing's melee damage scale
     * is worked out from the body before that swing's own cost is spent. The attack event (physiology spends at LOW) notes the
     * scale first, keyed to the player and the game tick; the damage hook of the same tick (sweep hits included) uses it.
     */
    public static void notePreSwingScale(Player player) {
        PRE_SWING.put(player.getUUID(), new PreSwing(player.level().getGameTime(), meleeDamageScale(player)));
    }

    /** Drops the player's noted pre-swing scale (logout). */
    public static void forgetPreSwing(Player player) {
        PRE_SWING.remove(player.getUUID());
    }

    /** The melee scale for a hit: the one noted at this tick's attack event, else the live scale. */
    public static double meleeDamageScaleForHit(Player player) {
        PreSwing noted = PRE_SWING.get(player.getUUID());
        return noted != null && noted.tick() == player.level().getGameTime() ? noted.scale() : meleeDamageScale(player);
    }

    /** Bow and crossbow draw time multiplier, clamped to [1, {@link #DRAW_TIME_CEILING}]. */
    public static double drawTimeScale(LivingEntity e) {
        return Math.max(1.0, Math.min(DRAW_TIME_CEILING, drawTimeScale.applyAsDouble(e)));
    }

    /** Strike wind-up length multiplier, clamped to [1, {@link #WINDUP_SCALE_CEILING}]: a tired body winds up slower, never faster. */
    public static double windupScale(LivingEntity e) {
        return Math.max(1.0, Math.min(WINDUP_SCALE_CEILING, windupScale.applyAsDouble(e)));
    }

    public static void setWindupScale(ToDoubleFunction<LivingEntity> f) {
        windupScale = Objects.requireNonNull(f);
    }

    public static void setAttackRechargeScale(ToDoubleFunction<LivingEntity> f) {
        attackRechargeScale = Objects.requireNonNull(f);
    }

    public static void setMeleeDamageScale(ToDoubleFunction<LivingEntity> f) {
        meleeDamageScale = Objects.requireNonNull(f);
    }

    public static void setDrawTimeScale(ToDoubleFunction<LivingEntity> f) {
        drawTimeScale = Objects.requireNonNull(f);
    }

    public static void setStaggeredRangedSpread(ToDoubleBiFunction<LivingEntity, Double> f) {
        staggeredRangedSpread = Objects.requireNonNull(f);
    }

    public static void setWindowScale(ToDoubleFunction<LivingEntity> f) {
        windowScale = Objects.requireNonNull(f);
    }

    public static void setIframeScale(ToDoubleFunction<LivingEntity> f) {
        iframeScale = Objects.requireNonNull(f);
    }

    public static void setCooldownScale(ToDoubleFunction<LivingEntity> f) {
        cooldownScale = Objects.requireNonNull(f);
    }

    public static void setPoiseMax(ToDoubleFunction<LivingEntity> f) {
        poiseMax = Objects.requireNonNull(f);
    }

    public static void setPoiseRegainScale(ToDoubleFunction<LivingEntity> f) {
        poiseRegainScale = Objects.requireNonNull(f);
    }

    public static void setPoiseDamage(ToDoubleBiFunction<LivingEntity, ItemStack> f) {
        poiseDamage = Objects.requireNonNull(f);
    }

    public static void setPoiseHit(PoiseHit f) {
        poiseHit = Objects.requireNonNull(f);
    }

    /** Players {@link #PLAYER_POISE}; mobs by their max health until part 2's data replaces this (GUESS). */
    public static double defaultPoiseMax(LivingEntity e) {
        return e instanceof Player ? PLAYER_POISE : Math.max(10.0, e.getMaxHealth());
    }

    /** The attacker's attack damage x {@link #POISE_PER_DAMAGE} (attribute value, main hand included). */
    public static double defaultPoiseDamage(LivingEntity attacker, ItemStack stack) {
        if (attacker == null) {
            return 0.0;
        }
        double damage = attacker.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE)
                ? attacker.getAttributeValue(Attributes.ATTACK_DAMAGE) : 1.0;
        return damage * POISE_PER_DAMAGE;
    }
}
