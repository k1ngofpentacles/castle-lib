package dev.movingcastle.castlelib.feature;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.neoforged.neoforge.common.conditions.ICondition;

/** Data condition {@code {"type": "castlelib:feature", "feature": "electrum"}}: true when a dependent opted in. */
public record FeatureCondition(Feature feature) implements ICondition {
    public static final MapCodec<FeatureCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Feature.CODEC.fieldOf("feature").forGetter(FeatureCondition::feature)).apply(i, FeatureCondition::new));

    @Override
    public boolean test(IContext context) {
        return CastleLibFeatures.enabled(feature);
    }

    /** The same test against another set (tests). */
    public boolean test(FeatureSet set) {
        return set.enabled(feature);
    }

    @Override
    public MapCodec<? extends ICondition> codec() {
        return CODEC;
    }

    @Override
    public String toString() {
        return "castlelib:feature(\"" + feature.getSerializedName() + "\")";
    }
}
