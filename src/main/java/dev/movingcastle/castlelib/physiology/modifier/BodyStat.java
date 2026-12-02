package dev.movingcastle.castlelib.physiology.modifier;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.util.StringRepresentable;

/**
 * One body stat (datapack registry {@code castlelib:body_stat}; build note "Step 3"). A stat is a {@link Side#GAIN} or a
 * {@link Side#COST}, never both (horizons §4.2, {@code USER} T3 "no offsets"). {@link #direction} is the way a row may move
 * the stat's value: for a gain, the way that is good for the player (crash length: {@link Direction#DOWN}, a gain makes the
 * crash shorter); for a cost, the way that makes the cost higher (adrenaline peak: {@code DOWN}, a cost makes the peak
 * smaller). After every source is combined the value is clamped once to {@code [floor, ceiling]}.
 *
 * <p>JSON: {@code {"side": "gain"|"cost", "combine": "product"|"sum", "direction": "up"|"down" (default up), "neutral",
 * "floor", "ceiling"}}. Other mods add stats with their own JSON under {@code data/<ns>/castlelib/body_stat/}.
 */
public record BodyStat(Side side, Combine combine, Direction direction, double neutral, double floor, double ceiling) {
    public enum Side implements StringRepresentable {
        GAIN("gain"), COST("cost");

        public static final Codec<Side> CODEC = StringRepresentable.fromEnum(Side::values);
        private final String name;

        Side(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /** {@code product}: multiplier rows ({@link ModifierRow}) multiply; {@code sum}: point rows ({@link PointRow}) add. */
    public enum Combine implements StringRepresentable {
        PRODUCT("product"), SUM("sum");

        public static final Codec<Combine> CODEC = StringRepresentable.fromEnum(Combine::values);
        private final String name;

        Combine(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /** The way a row may move the value (see the class note). */
    public enum Direction implements StringRepresentable {
        UP("up"), DOWN("down");

        public static final Codec<Direction> CODEC = StringRepresentable.fromEnum(Direction::values);
        private final String name;

        Direction(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    public static final Codec<BodyStat> CODEC = RecordCodecBuilder.<BodyStat>create(i -> i.group(
            Side.CODEC.fieldOf("side").forGetter(BodyStat::side),
            Combine.CODEC.fieldOf("combine").forGetter(BodyStat::combine),
            Direction.CODEC.optionalFieldOf("direction", Direction.UP).forGetter(BodyStat::direction),
            Codec.DOUBLE.fieldOf("neutral").forGetter(BodyStat::neutral),
            Codec.DOUBLE.fieldOf("floor").forGetter(BodyStat::floor),
            Codec.DOUBLE.fieldOf("ceiling").forGetter(BodyStat::ceiling)
    ).apply(i, BodyStat::new)).validate(s -> s.floor() <= s.neutral() && s.neutral() <= s.ceiling()
            ? DataResult.success(s)
            : DataResult.error(() -> "body stat needs floor <= neutral <= ceiling: " + s));

    /** The value clamped to {@code [floor, ceiling]} (the one ceiling per stat). */
    public double clamp(double v) {
        return v < floor ? floor : (v > ceiling ? ceiling : v);
    }
}
