package dev.movingcastle.castlelib.world.brain.event;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.movingcastle.castlelib.world.brain.WorldBrainTables;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;

/**
 * One {@code world_brain/events} entry (an event instance): the kind that runs it, whether it is on, its role tags (role name
 * to entity type tag), its numbers (name to value; every number of a vanilla instance is provisional) and the cooldown per
 * 256-block region in ticks. No rule language (RULING Q4): the kind in code reads these fields.
 */
public record EventEntry(int format, ResourceLocation kind, boolean enabled, Map<String, ResourceLocation> roles,
        Map<String, Double> numbers, int cooldownTicks, Map<String, Call> calls) {
    /**
     * lq-333 p2c: one animal call of a tell, by reference to a Castle Lib sound event: the sound, how many times it plays
     * ({@code repeat}, default 1) and the ticks between plays ({@code gap_ticks}, default 0).
     */
    public record Call(ResourceLocation sound, int repeat, int gapTicks) {
        public static final Codec<Call> CODEC = RecordCodecBuilder.create(i -> i.group(
                ResourceLocation.CODEC.fieldOf("sound").forGetter(Call::sound),
                Codec.INT.optionalFieldOf("repeat", 1).forGetter(Call::repeat),
                Codec.INT.optionalFieldOf("gap_ticks", 0).forGetter(Call::gapTicks)
        ).apply(i, Call::new));
    }

    public static final Codec<EventEntry> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.optionalFieldOf("format", WorldBrainTables.KNOWN_FORMAT).forGetter(EventEntry::format),
            ResourceLocation.CODEC.fieldOf("kind").forGetter(EventEntry::kind),
            Codec.BOOL.optionalFieldOf("enabled", true).forGetter(EventEntry::enabled),
            Codec.unboundedMap(Codec.STRING, ResourceLocation.CODEC).optionalFieldOf("roles", Map.of()).forGetter(EventEntry::roles),
            Codec.unboundedMap(Codec.STRING, Codec.DOUBLE).optionalFieldOf("numbers", Map.of()).forGetter(EventEntry::numbers),
            Codec.INT.optionalFieldOf("cooldown_ticks", 0).forGetter(EventEntry::cooldownTicks),
            Codec.unboundedMap(Codec.STRING, Call.CODEC).optionalFieldOf("calls", Map.of()).forGetter(EventEntry::calls)
    ).apply(i, EventEntry::new));

    /** A call row by key (an entity type id, or {@code set_out/<type id>}), or null. */
    @Nullable
    public Call call(String key) {
        return calls.get(key);
    }

    /** A number by name, or {@code fallback}. */
    public double num(String key, double fallback) {
        Double v = numbers.get(key);
        return v == null ? fallback : v;
    }

    /** The entity type tag of a role, or null. */
    @Nullable
    public TagKey<EntityType<?>> roleTag(String role) {
        ResourceLocation id = roles.get(role);
        return id == null ? null : TagKey.create(Registries.ENTITY_TYPE, id);
    }
}
