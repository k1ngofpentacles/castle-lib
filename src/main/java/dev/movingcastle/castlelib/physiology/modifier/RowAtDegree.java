package dev.movingcastle.castlelib.physiology.modifier;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * A row held at a degree: {@code {stat, full | per_unit, degree}}. For a {@link ModifierRow} the degree is usually 0..1
 * (a path's step {@code k / 6}); for a {@link PointRow} it is the count of units. A negative degree is rejected.
 */
public record RowAtDegree(BodyRow row, double degree) {
    public static final Codec<RowAtDegree> CODEC = RecordCodecBuilder.create(i -> i.group(
            BodyRow.MAP_CODEC.forGetter(RowAtDegree::row),
            Codec.DOUBLE.fieldOf("degree").forGetter(RowAtDegree::degree)
    ).apply(i, RowAtDegree::new));

    /** The row's amount at this degree. */
    public double amount() {
        return row.at(degree);
    }
}
