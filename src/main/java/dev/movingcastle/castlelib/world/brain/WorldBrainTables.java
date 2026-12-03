package dev.movingcastle.castlelib.world.brain;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.data.CastleTable;
import dev.movingcastle.castlelib.data.CastleTables;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The two data tables of the world brain: {@code castlelib/world_brain/dimensions} and {@code castlelib/world_brain/modes}
 * (under {@code data/<ns>/}), and their cached lookups. Mode resolution follows the weapon movesets: an entry naming the type's
 * id beats one matching by tag, then the higher priority, then the file id. The per-type result is cached and cleared on reload
 * and on a tags update.
 */
public final class WorldBrainTables {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib/worldbrain");

    /** The newest {@code format} of the table records this build knows; a newer file is warned about once. */
    public static final int KNOWN_FORMAT = 1;

    /** One {@code world_brain/dimensions} entry. */
    public record DimensionEntry(int format, ResourceLocation dimension, boolean enabled) {
        public static final Codec<DimensionEntry> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.optionalFieldOf("format", KNOWN_FORMAT).forGetter(DimensionEntry::format),
                ResourceLocation.CODEC.fieldOf("dimension").forGetter(DimensionEntry::dimension),
                Codec.BOOL.fieldOf("enabled").forGetter(DimensionEntry::enabled)
        ).apply(i, DimensionEntry::new));
    }

    /** A mode entry with its file id (for ordering). */
    public record Ranked(ResourceLocation id, ModeEntry entry) {
    }

    private static final Comparator<Ranked> ORDER = Comparator.<Ranked>comparingInt(r -> r.entry.priority()).reversed()
            .thenComparing(r -> r.id.toString());

    private static CastleTable<DimensionEntry> dimensions;
    private static CastleTable<ModeEntry> modes;
    private static volatile Map<ResourceLocation, Boolean> dimensionCache = Map.of();
    private static volatile List<Ranked> ranked = List.of();
    private static final Map<EntityType<?>, Optional<ModeEntry>> MODE_CACHE = new ConcurrentHashMap<>();
    private static final Set<String> WARNED = new HashSet<>();

    private WorldBrainTables() {
    }

    static void init() {
        dimensions = CastleTables.register(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "world_brain_dimensions"),
                "castlelib/world_brain/dimensions", DimensionEntry.CODEC);
        modes = CastleTables.register(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "world_brain_modes"),
                "castlelib/world_brain/modes", ModeEntry.CODEC);
        dimensions.onLoad(WorldBrainTables::rebuildDimensions);
        modes.onLoad(WorldBrainTables::rebuildModes);
        NeoForge.EVENT_BUS.addListener((TagsUpdatedEvent e) -> MODE_CACHE.clear());
    }

    private static void rebuildDimensions() {
        Map<ResourceLocation, Boolean> out = new HashMap<>();
        // all() is in file id order, so the last entry for a dimension wins, deterministically.
        for (Map.Entry<ResourceLocation, DimensionEntry> e : dimensions.all().entrySet()) {
            checkFormat("world_brain/dimensions", e.getKey(), e.getValue().format());
            out.put(e.getValue().dimension(), e.getValue().enabled());
        }
        dimensionCache = Map.copyOf(out);
    }

    private static void rebuildModes() {
        List<Ranked> out = new ArrayList<>();
        for (Map.Entry<ResourceLocation, ModeEntry> e : modes.all().entrySet()) {
            checkFormat("world_brain/modes", e.getKey(), e.getValue().format());
            out.add(new Ranked(e.getKey(), e.getValue()));
        }
        out.sort(ORDER);
        ranked = List.copyOf(out);
        MODE_CACHE.clear();
    }

    private static void checkFormat(String table, ResourceLocation id, int format) {
        if (format > KNOWN_FORMAT && WARNED.add(table + "/" + id)) {
            LOG.warn("Castle Lib world brain: file data/{}/castlelib/{}/{}.json has format {} but this build knows format {}; reading it as format {}",
                    id.getNamespace(), table, id.getPath(), format, KNOWN_FORMAT, KNOWN_FORMAT);
        }
    }

    /** True when the table enables this dimension; a dimension no entry names is off. */
    public static boolean dimensionEnabled(ResourceLocation dimension) {
        return dimensionCache.getOrDefault(dimension, Boolean.FALSE);
    }

    /** The entry that decides this type, or empty. Cached per type. */
    public static Optional<ModeEntry> entryFor(EntityType<?> type) {
        return MODE_CACHE.computeIfAbsent(type, t -> resolve(t, ranked));
    }

    /** The mode of a type; {@code none} when no entry covers it. */
    public static BrainMode modeOf(EntityType<?> type) {
        return entryFor(type).map(ModeEntry::mode).orElse(BrainMode.NONE);
    }

    /** The pure lookup over {@code candidates}, which must be sorted by priority then id: id matches first, then tag matches. */
    public static Optional<ModeEntry> resolve(EntityType<?> type, Collection<Ranked> candidates) {
        ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
        Ranked bestId = null;
        Ranked bestTag = null;
        for (Ranked r : candidates) {
            boolean idHit = false;
            boolean tagHit = false;
            for (ModeEntry.TypeRef ref : r.entry.types()) {
                if (ref.tag()) {
                    if (!tagHit && type.is(ref.tagKey())) {
                        tagHit = true;
                    }
                } else if (ref.id().equals(key)) {
                    idHit = true;
                    break;
                }
            }
            if (idHit) {
                if (bestId == null || ORDER.compare(r, bestId) < 0) {
                    bestId = r;
                }
            } else if (tagHit) {
                if (bestTag == null || ORDER.compare(r, bestTag) < 0) {
                    bestTag = r;
                }
            }
        }
        Ranked win = bestId != null ? bestId : bestTag;
        return Optional.ofNullable(win == null ? null : win.entry);
    }

    /** Sorted copy for {@link #resolve}. */
    public static List<Ranked> sorted(Collection<Ranked> in) {
        List<Ranked> out = new ArrayList<>(in);
        out.sort(ORDER);
        return out;
    }

    public static int modeEntryCount() {
        return ranked.size();
    }

    public static int dimensionEntryCount() {
        return dimensionCache.size();
    }
}
