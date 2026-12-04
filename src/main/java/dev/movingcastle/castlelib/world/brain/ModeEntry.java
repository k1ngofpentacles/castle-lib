package dev.movingcastle.castlelib.world.brain;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;

/**
 * One {@code world_brain/modes} entry. {@code types} lists entity type ids, or {@code #tag} ids; an id match beats a tag match.
 * {@code priority} orders entries of the same match kind (higher wins, then file id).
 */
public record ModeEntry(int format, List<TypeRef> types, BrainMode mode, int priority, Optional<Integer> brainGoalPriority,
        Optional<FlightMode> flightMode, Optional<ResourceLocation> herdWith, Optional<Double> fleeSpeed,
        Optional<Double> alarmWalkRange) {

    /** A type id, or a tag when {@code tag} is set. */
    public record TypeRef(boolean tag, ResourceLocation id) {
        public static final Codec<TypeRef> CODEC = Codec.STRING.comapFlatMap(s -> {
            boolean tag = s.startsWith("#");
            ResourceLocation id = ResourceLocation.tryParse(tag ? s.substring(1) : s);
            return id == null ? DataResult.error(() -> "bad type reference " + s) : DataResult.success(new TypeRef(tag, id));
        }, r -> (r.tag ? "#" : "") + r.id);

        public TagKey<EntityType<?>> tagKey() {
            return TagKey.create(Registries.ENTITY_TYPE, id);
        }
    }

    public static final Codec<ModeEntry> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.optionalFieldOf("format", WorldBrainTables.KNOWN_FORMAT).forGetter(ModeEntry::format),
            TypeRef.CODEC.listOf().fieldOf("types").forGetter(ModeEntry::types),
            BrainMode.CODEC.fieldOf("mode").forGetter(ModeEntry::mode),
            Codec.INT.optionalFieldOf("priority", 0).forGetter(ModeEntry::priority),
            Codec.INT.optionalFieldOf("brain_goal_priority").forGetter(ModeEntry::brainGoalPriority),
            FlightMode.CODEC.optionalFieldOf("flight_mode").forGetter(ModeEntry::flightMode),
            ResourceLocation.CODEC.optionalFieldOf("herd_with").forGetter(ModeEntry::herdWith),
            // the type's own panic speed multiplier (anchors section 6); flights use it unless the event data names one
            Codec.DOUBLE.optionalFieldOf("flee_speed").forGetter(ModeEntry::fleeSpeed),
            // the distance (blocks) at which a walking player alarms this type; the event's walk_range stands in when absent
            Codec.DOUBLE.optionalFieldOf("alarm_walk_range").forGetter(ModeEntry::alarmWalkRange)
    ).apply(i, ModeEntry::new));
}
