package dev.movingcastle.castlelib.structure;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;

/** One palette of a mix, with its weight (at least 1). */
public record WeightedPalette(ResourceLocation palette, int weight) {
    public static final Codec<WeightedPalette> CODEC = RecordCodecBuilder.create(i -> i.group(
            ResourceLocation.CODEC.fieldOf("palette").forGetter(WeightedPalette::palette),
            Codec.intRange(1, 1000).optionalFieldOf("weight", 1).forGetter(WeightedPalette::weight))
            .apply(i, WeightedPalette::new));
}
