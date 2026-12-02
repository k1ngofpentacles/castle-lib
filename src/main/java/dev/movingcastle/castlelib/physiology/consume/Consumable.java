package dev.movingcastle.castlelib.physiology.consume;

/**
 * One row of {@code data/<ns>/castlelib/consumables/*.json} (design §9, build note "Step 2c"). Part 2c1 uses
 * {@code ethanolG}; the others are read and stored for 2c2 (blood, infection) and 2c3 (stimulant, magic kind, food,
 * saturation). {@code slowOnset} is reserved ({@code USER} B2w: off), read and unused. {@code magicKind} defaults by the
 * row's namespace ({@code witchery} witchcraft, {@code botania} mana), else null.
 *
 * @param key the row as written ({@code item ns:path}, {@code tag ns:path}, with {@code fluid ns:path} when it has one)
 */
public record Consumable(String key, double ethanolG, double bloodMl, double infectionChance, double stimulant,
                         String magicKind, int food, double saturation, boolean slowOnset) {
}
