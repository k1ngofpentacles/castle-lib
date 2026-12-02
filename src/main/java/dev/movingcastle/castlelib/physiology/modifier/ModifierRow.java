package dev.movingcastle.castlelib.physiology.modifier;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.resources.ResourceLocation;

/**
 * A multiplier row {@code {stat, full}} on a product stat: at degree {@code d} the multiplier is
 * {@code 1 + (full - 1) x d} ({@code USER} T4, linear), never under 0.
 */
public record ModifierRow(ResourceLocation stat, double full) implements BodyRow {
    public static final MapCodec<ModifierRow> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ResourceLocation.CODEC.fieldOf("stat").forGetter(ModifierRow::stat),
            Codec.DOUBLE.fieldOf("full").forGetter(ModifierRow::full)
    ).apply(i, ModifierRow::new));

    public static final Codec<ModifierRow> CODEC = MAP_CODEC.codec();

    @Override
    public double at(double d) {
        return Math.max(0.0, 1.0 + (full - 1.0) * d);
    }
}
