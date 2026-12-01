package dev.movingcastle.castlelib.mobcast;

import com.mojang.datafixers.util.Pair;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import org.slf4j.Logger;

/** The kit, datapack registry castlelib:casting_kit (synced), files data/&lt;ns&gt;/castlelib/casting_kit/&lt;id&gt;.json. */
public record CastingKit(
        HolderSet<EntityType<?>> entities,
        ResourceLocation tier,
        int capacity,
        Loadout loadout,
        List<KitMove> moves,
        Map<String, Float> preference
) {
    private static final Logger LOG = LogUtils.getLogger();
    public static final int DEFAULT_CAPACITY = MobCastTuning.DEFAULT_CAPACITY_VIS;

    /** A list of moves where one with an unregistered {@code type} is dropped with one WARN; any other error stays an error. */
    static final Codec<List<KitMove>> LENIENT_MOVES = Codec.of(KitMove.CODEC.listOf(), new com.mojang.serialization.Decoder<>() {
        @Override
        public <T> DataResult<Pair<List<KitMove>, T>> decode(DynamicOps<T> ops, T input) {
            DataResult<Stream<T>> stream = ops.getStream(input);
            if (stream.error().isPresent()) {
                return DataResult.error(() -> stream.error().get().message());
            }
            List<KitMove> out = new ArrayList<>();
            for (T element : stream.result().get().toList()) {
                Dynamic<T> dyn = new Dynamic<>(ops, element);
                Optional<String> type = dyn.get("type").asString().result();
                if (type.isPresent()) {
                    ResourceLocation id = ResourceLocation.tryParse(type.get());
                    if (id != null && !CastRegistries.MOVE_TYPES.containsKey(id)) {
                        // A codec has no view of the kit's own file id, so the line names the move id and the type.
                        LOG.warn("Casting kit: move '{}' dropped, unknown move type '{}'", dyn.get("id").asString("?"), id);
                        continue;
                    }
                }
                DataResult<Pair<KitMove, T>> move = KitMove.CODEC.decode(ops, element);
                if (move.error().isPresent()) {
                    return DataResult.error(() -> move.error().get().message());
                }
                out.add(move.result().get().getFirst());
            }
            return DataResult.success(Pair.of(List.copyOf(out), ops.empty()));
        }
    });

    public static final Codec<CastingKit> CODEC = RecordCodecBuilder.create(i -> i.group(
            RegistryCodecs.homogeneousList(Registries.ENTITY_TYPE).fieldOf("entities").forGetter(CastingKit::entities),
            ResourceLocation.CODEC.fieldOf("tier").forGetter(CastingKit::tier),
            Codec.INT.optionalFieldOf("capacity", DEFAULT_CAPACITY).forGetter(CastingKit::capacity),
            Loadout.CODEC.optionalFieldOf("loadout", Loadout.EMPTY).forGetter(CastingKit::loadout),
            LENIENT_MOVES.optionalFieldOf("moves", List.of()).forGetter(CastingKit::moves),
            Codec.unboundedMap(Codec.STRING, Codec.FLOAT).optionalFieldOf("preference", Map.of()).forGetter(CastingKit::preference)
    ).apply(i, CastingKit::new));
}
