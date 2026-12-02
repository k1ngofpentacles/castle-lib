package dev.movingcastle.castlelib.physiology.modifier;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.resources.ResourceLocation;

/** A point row {@code {stat, per_unit}} on a sum stat: at degree (units) {@code d} it adds {@code per_unit x d}. */
public record PointRow(ResourceLocation stat, double perUnit) implements BodyRow {
    public static final MapCodec<PointRow> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ResourceLocation.CODEC.fieldOf("stat").forGetter(PointRow::stat),
            Codec.DOUBLE.fieldOf("per_unit").forGetter(PointRow::perUnit)
    ).apply(i, PointRow::new));

    public static final Codec<PointRow> CODEC = MAP_CODEC.codec();

    @Override
    public double at(double d) {
        return perUnit * d;
    }
}
