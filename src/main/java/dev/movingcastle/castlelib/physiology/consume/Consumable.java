package dev.movingcastle.castlelib.physiology.consume;

/**
 * One row of {@code data/<ns>/castlelib/consumables/*.json} (design §9, build note "Step 2c"). Part 2c1 uses
 * {@code ethanolG}; 2c2 blood and infection; 2c3 {@code stimulant} (a {@code true} row masks fatigue, §9.5; read as 1, a
 * number above 0 counts too), {@code magicKind} (its {@code magic_costs} row is charged once per drink, §9.5.1) and
 * {@code manaJolt} (Mana in a Bottle's extra roll from the bottle's seed). {@code slowOnset} is reserved ({@code USER} B2w:
 * off), read and unused. {@code magicKind} defaults by the row's namespace ({@code witchery} witchcraft, {@code botania}
 * mana), else null.
 *
 * @param key the row as written ({@code item ns:path}, {@code tag ns:path}, with {@code fluid ns:path} when it has one)
 */
public record Consumable(String key, double ethanolG, double bloodMl, double infectionChance, double stimulant,
                         String magicKind, int food, double saturation, boolean slowOnset, boolean manaJolt) {
}
