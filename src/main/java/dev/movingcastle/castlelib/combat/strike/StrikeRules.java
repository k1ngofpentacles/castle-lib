package dev.movingcastle.castlelib.combat.strike;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.movingcastle.castlelib.combat.CombatHooks;
import dev.movingcastle.castlelib.combat.hitstun.HitTier;
import dev.movingcastle.castlelib.combat.hitstun.HitstunRules;
import dev.movingcastle.castlelib.combat.moveset.Moveset;

import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.ItemAttributeModifiers;

/**
 * The wind-up length rule (design docs/design/castle-lib-strike-windup.md 15.2, 15.4), computed once per weapon class at
 * data load and never per swing:
 * <pre>W = clamp(roundHalfUp(1.25 + 0.35 x damage + 0.35 x stagger + step + 2 x (reach - 3) + 0.04 x (tracking - 75)), 6, 14)</pre>
 * (step: light 0, medium 0, heavy and break 2). {@code D} is 2 up to W 9 and 3 from W 10; the hold is {@code clamp(round(0.4 x stagger), braced_below, hold_cap 6)}.
 * Player-side modifiers (Strength, enchantments, tiredness) never enter: the inputs are the reference item's DEFAULT
 * attributes. The constants live in {@code data/castlelib/castlelib/strike_rules.json}.
 * <p>
 * DECIDED(strike-length-per-class, decisions.md:728): W belongs to the weapon class through the moveset's reference item.
 */
public final class StrikeRules {
    private StrikeRules() {
    }

    /**
     * The constants of the rule. Every one is a GUESS until the reaction test (design 15.2); the defaults equal the
     * shipped file. The hold (lq-393a, design combat-martial-arts 4.4, USER decisions.md:780): {@code holdShare} 0.4 x poise
     * damage, at most {@code holdCap} 6, and at least {@code deliveryHold} 6 once the strike is in its delivery.
     */
    public record Params(double base, double damage, double stagger, Map<HitTier, Integer> step, double reach,
                         double reachBase, double tracking, double referenceTracking, int min, int max,
                         int deliveryShort, int deliveryLong, int deliveryLongFrom, double holdShare, int lintTicks,
                         double playerBaseDamage, int holdCap, int deliveryHold) {
        public Params {
            step = Map.copyOf(step);
        }

        // the fit to the user's targets, 7 / 7 / 11 / 11 (decisions.md:778, :783; lq-393b), equal to the shipped file
        public static final Params DEFAULT = new Params(1.25, 0.35, 0.35, steps(0, 0, 2, 2, 0), 2.0, 3.0, 0.04, 75.0,
                6, 14, 2, 3, 10, 0.4, 3, 1.0, 6, 6); // hold = round(0.4 x poise damage) capped at 6, 6 at least in the delivery (design combat-martial-arts 4.4, USER decisions.md:780)

        private static Map<HitTier, Integer> steps(int light, int medium, int heavy, int brk, int tick) {
            Map<HitTier, Integer> m = new EnumMap<>(HitTier.class);
            m.put(HitTier.LIGHT, light);
            m.put(HitTier.MEDIUM, medium);
            m.put(HitTier.HEAVY, heavy);
            m.put(HitTier.BREAK, brk); // LANE: break counts as heavy
            m.put(HitTier.TICK, tick);
            return m;
        }

        /** The file's keys over the defaults (a missing or non-number key keeps its default). */
        public static Params fromJson(JsonElement json) {
            Params d = DEFAULT;
            if (json == null || !json.isJsonObject()) {
                return d;
            }
            JsonObject o = json.getAsJsonObject();
            Map<HitTier, Integer> step = new EnumMap<>(d.step());
            if (o.get("step") != null && o.get("step").isJsonObject()) {
                JsonObject s = o.getAsJsonObject("step");
                for (HitTier t : HitTier.values()) {
                    step.put(t, (int) num(s, t.name().toLowerCase(java.util.Locale.ROOT), d.step().get(t)));
                }
            }
            JsonObject del = o.get("delivery") != null && o.get("delivery").isJsonObject() ? o.getAsJsonObject("delivery") : new JsonObject();
            return new Params(num(o, "base", d.base()), num(o, "damage", d.damage()), num(o, "stagger", d.stagger()), step,
                    num(o, "reach", d.reach()), num(o, "reach_base", d.reachBase()), num(o, "tracking", d.tracking()),
                    num(o, "reference_tracking", d.referenceTracking()), (int) num(o, "min", d.min()), (int) num(o, "max", d.max()),
                    (int) num(del, "short", d.deliveryShort()), (int) num(del, "long", d.deliveryLong()),
                    (int) num(del, "long_from", d.deliveryLongFrom()), num(o, "hold_share", d.holdShare()),
                    (int) num(o, "lint_ticks", d.lintTicks()), num(o, "player_base_damage", d.playerBaseDamage()),
                    (int) num(o, "hold_cap", d.holdCap()), (int) num(o, "delivery_hold", d.deliveryHold()));
        }

        private static double num(JsonObject o, String key, double fallback) {
            JsonElement e = o.get(key);
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
                return fallback;
            }
            return e.getAsDouble();
        }
    }

    /** One weapon's computation: the resolved spec, the four inputs, and what the rule alone would have given. */
    public record Computed(StrikeSpec spec, double damage, double stagger, int step, double reach, double tracking,
                           int ruleWindup, int ruleDelivery, int ruleHold) {
    }

    private static volatile Params params = Params.DEFAULT;

    /** The rule's constants (the shipped file's, after the first reload). */
    public static Params params() {
        return params;
    }

    /** Replaces the constants (the reload listener; tests). */
    public static void publish(Params p) {
        params = p == null ? Params.DEFAULT : p;
    }

    /**
     * Computes one weapon: {@code moveset} supplies tier, damage multiplier, poise damage, tracking and overrides;
     * {@code item} is the weapon itself, whose default attributes are read when the moveset names no reference item.
     */
    public static Computed compute(Moveset moveset, Item item, Params p, HitstunRules hit) {
        Item ref = moveset.strike().reference().flatMap(BuiltInRegistries.ITEM::getOptional).orElse(item);
        double damage = attribute(ref, Attributes.ATTACK_DAMAGE, p.playerBaseDamage()) * moveset.damage();
        double stagger = moveset.poiseDamage().orElse(damage * CombatHooks.POISE_PER_DAMAGE);
        int step = moveset.tier().map(t -> p.step().getOrDefault(t, 0)).orElse(0);
        double reach = attribute(ref, Attributes.ENTITY_INTERACTION_RANGE, p.reachBase());
        double tracking = moveset.strike().trackDeg().orElse(p.referenceTracking());

        double sum = p.base() + p.damage() * damage + p.stagger() * stagger + step + p.reach() * (reach - 3.0)
                + p.tracking() * (tracking - p.referenceTracking());
        int ruleW = clamp((int) Math.floor(sum + 0.5 + 1e-9), p.min(), p.max());
        int ruleD = deliveryFor(ruleW, p);
        int lo = hit.bracedBelow();
        int hi = Math.max(lo, p.holdCap());
        int ruleHold = clamp((int) Math.round(p.holdShare() * stagger), lo, hi);

        Moveset.Strike s = moveset.strike();
        boolean override = s.windupTicks().isPresent() || s.windupDelivery().isPresent();
        int w = s.windupTicks().map(v -> clamp(v, 1, 31)).orElse(ruleW);
        int d = s.windupDelivery().map(v -> clamp(v, 1, 31)).orElse(s.windupTicks().isPresent() ? deliveryFor(w, p) : ruleD);
        int hold = s.windupHold().map(v -> clamp(v, 1, 31)).orElse(ruleHold);
        int smash = s.smashWindup().map(v -> clamp(v, 0, 31)).orElse(StrikeSpec.NO_SMASH);
        boolean smashTier = moveset.tiers().map(t -> t.smash().isPresent()).orElse(false);
        int crit = s.critWindup().map(v -> clamp(v, 0, 31)).orElse(StrikeSpec.DEFAULT_CRIT_WINDUP);
        return new Computed(new StrikeSpec(w, d, hold, tracking, smash, override, smashTier, crit), damage, stagger, step, reach, tracking,
                ruleW, ruleD, ruleHold);
    }

    /** D for a wind-up of {@code w} ticks. */
    public static int deliveryFor(int w, Params p) {
        return w >= p.deliveryLongFrom() ? p.deliveryLong() : p.deliveryShort();
    }

    /**
     * The lint of an override: a warning when the moveset's W is more than {@link Params#lintTicks} from the rule's, else
     * null. Pure; the caller logs it once per reload.
     */
    public static String lint(String movesetId, Computed c, Params p) {
        if (!c.spec().override() || Math.abs(c.spec().windup() - c.ruleWindup()) <= p.lintTicks()) {
            return null;
        }
        return "moveset " + movesetId + " overrides the wind-up to " + c.spec().windup() + " ticks; the length rule gives "
                + c.ruleWindup() + " (more than " + p.lintTicks() + " ticks apart)";
    }

    /** The default value of {@code attribute} for an item's main hand: base plus its default modifiers (add, then multiply). */
    public static double attribute(Item item, Holder<Attribute> attribute, double base) {
        ItemAttributeModifiers mods = item.components().getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        double add = 0.0;
        double mulBase = 0.0;
        double mulTotal = 1.0;
        List<AttributeModifier> list = new ArrayList<>();
        for (ItemAttributeModifiers.Entry e : mods.modifiers()) {
            if ((e.slot() == EquipmentSlotGroup.MAINHAND || e.slot() == EquipmentSlotGroup.ANY) && e.attribute().equals(attribute)) {
                list.add(e.modifier());
            }
        }
        for (AttributeModifier m : list) {
            switch (m.operation()) {
                case ADD_VALUE -> add += m.amount();
                case ADD_MULTIPLIED_BASE -> mulBase += m.amount();
                case ADD_MULTIPLIED_TOTAL -> mulTotal *= 1.0 + m.amount();
            }
        }
        double v = base + add;
        return v * (1.0 + mulBase) * mulTotal;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
