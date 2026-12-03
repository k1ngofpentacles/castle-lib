package dev.movingcastle.castlelib.structure;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;

/**
 * A faction palette (data table {@code castlelib/palettes}): roles to block families or plain blocks, plus explicit
 * single-block overrides keyed by placeholder block id.
 */
public record PaletteData(Map<String, ResourceLocation> roles, Map<ResourceLocation, ResourceLocation> blocks) {
    public static final Codec<PaletteData> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.unboundedMap(Codec.STRING, ResourceLocation.CODEC).optionalFieldOf("roles", Map.of()).forGetter(PaletteData::roles),
            Codec.unboundedMap(ResourceLocation.CODEC, ResourceLocation.CODEC).optionalFieldOf("blocks", Map.of()).forGetter(PaletteData::blocks))
            .apply(i, PaletteData::new));
}
