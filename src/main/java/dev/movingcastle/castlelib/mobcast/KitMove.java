package dev.movingcastle.castlelib.mobcast;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;

/**
 * One entry of a kit's {@code moves} list: the common fields, then the type's own fields flattened beside them.
 * JSON keys: id, type (+ the type's fields), weight, hand, min_range, max_range, cooldown, when, telegraph, then, preference.
 */
public record KitMove(
        String id,
        MoveSpec spec,
        int weight,
        CastHand hand,
        float minRange, float maxRange,
        int cooldown,
        List<CastCondition> when,
        Optional<Integer> telegraph,
        Optional<Then> then,
        Optional<String> preference
) {
    public static final Codec<KitMove> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("id").forGetter(KitMove::id),
            CastRegistries.MOVE_SPEC_CODEC.forGetter(KitMove::spec),
            Codec.INT.optionalFieldOf("weight", 1).forGetter(KitMove::weight),
            CastHand.CODEC.optionalFieldOf("hand", CastHand.MAIN).forGetter(KitMove::hand),
            Codec.FLOAT.optionalFieldOf("min_range", 0f).forGetter(KitMove::minRange),
            Codec.FLOAT.optionalFieldOf("max_range", 16f).forGetter(KitMove::maxRange),
            Codec.INT.optionalFieldOf("cooldown", 0).forGetter(KitMove::cooldown),
            CastRegistries.CONDITION_CODEC.listOf().optionalFieldOf("when", List.of()).forGetter(KitMove::when),
            Codec.INT.optionalFieldOf("telegraph").forGetter(KitMove::telegraph),
            Then.CODEC.optionalFieldOf("then").forGetter(KitMove::then),
            Codec.STRING.optionalFieldOf("preference").forGetter(KitMove::preference)
    ).apply(i, KitMove::new));
}
