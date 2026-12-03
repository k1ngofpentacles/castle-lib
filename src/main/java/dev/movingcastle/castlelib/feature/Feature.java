package dev.movingcastle.castlelib.feature;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

/** A Castle Lib system that loads only when a dependent asks for it ({@link CastleLibFeatures#require}). */
public enum Feature implements StringRepresentable {
    COMBAT_WINDOWS("combat_windows"),
    ELECTRUM("electrum"),
    SILVER_ORES("silver_ores"),
    STRUCTURE_PALETTES("structure_palettes");

    public static final Codec<Feature> CODEC = StringRepresentable.fromEnum(Feature::values);

    private final String serialized;

    Feature(String serialized) {
        this.serialized = serialized;
    }

    @Override
    public String getSerializedName() {
        return serialized;
    }
}
