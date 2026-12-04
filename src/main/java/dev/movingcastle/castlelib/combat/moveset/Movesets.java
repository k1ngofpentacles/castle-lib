package dev.movingcastle.castlelib.combat.moveset;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;

import dev.movingcastle.castlelib.combat.strike.StrikeRules;
import dev.movingcastle.castlelib.combat.strike.StrikeSpec;
import dev.movingcastle.castlelib.combat.strike.StrikeTable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The weapon movesets (design: docs/design/castle-lib-combat.md section 4): reload listener {@code castlelib:movesets}
 * over {@code data/<ns>/castlelib/movesets/*.json}, and the lookup other mods and the rig read.
 * <p>
 * Lookup: movesets naming the item's id win over movesets matching it by tag; within each group the highest
 * {@code priority} wins, ties by file id (ascending). The result is cached per {@link Item}; the cache is cleared when the
 * data is published (reload) and on every {@code TagsUpdatedEvent}, so a hit never walks tags. Server data only: there
 * is no client sync this step.
 */
public final class Movesets {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib/movesets");
    /** Data directory under {@code data/<ns>/}. */
    public static final String DIRECTORY = "castlelib/movesets";
    public static final ResourceLocation LISTENER_ID = ResourceLocation.fromNamespaceAndPath("castlelib", "movesets");

    private static final Comparator<Moveset> ORDER = Comparator.comparingInt(Moveset::priority).reversed()
            .thenComparing(m -> m.id().toString());

    private static volatile Map<ResourceLocation, Moveset> all = Map.of();
    private static volatile List<String> lastErrors = List.of();
    private static final Map<Item, Optional<Moveset>> CACHE = new ConcurrentHashMap<>();

    private Movesets() {
    }

    /** The moveset of the stack's item, or empty (empty stacks and items no moveset covers). Cached per item. */
    public static Optional<Moveset> forItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return Optional.empty();
        }
        Item item = stack.getItem();
        return CACHE.computeIfAbsent(item, it -> resolve(it, all.values()));
    }

    /** Every loaded moveset by file id (immutable, file id order). */
    public static Map<ResourceLocation, Moveset> all() {
        return all;
    }

    /** The main hand moveset's perfect block window in ticks, or -1 (no moveset, or it names no window). Read by part 1. */
    public static int perfectBlockTicks(LivingEntity entity) {
        if (entity == null) {
            return -1;
        }
        return forItem(entity.getMainHandItem()).map(Moveset::perfectBlockTicks).orElse(-1);
    }

    /**
     * The pure lookup over {@code candidates} (no cache): id matches first, then tag matches, highest priority wins.
     * Public so tests and other mods can resolve against a chosen set.
     */
    public static Optional<Moveset> resolve(Item item, Collection<Moveset> candidates) {
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(item);
        Moveset byId = null;
        Moveset byTag = null;
        for (Moveset m : candidates) {
            boolean idHit = false;
            boolean tagHit = false;
            for (Moveset.ItemRef ref : m.items()) {
                if (ref.tag()) {
                    if (!tagHit && item.builtInRegistryHolder().is(ref.tagKey())) {
                        tagHit = true;
                    }
                } else if (ref.id().equals(key)) {
                    idHit = true;
                    break;
                }
            }
            if (idHit) {
                if (byId == null || ORDER.compare(m, byId) < 0) {
                    byId = m;
                }
            } else if (tagHit) {
                if (byTag == null || ORDER.compare(m, byTag) < 0) {
                    byTag = m;
                }
            }
        }
        return Optional.ofNullable(byId != null ? byId : byTag);
    }

    /** Decodes one file; throws {@link IllegalArgumentException} with the codec's message on bad data. */
    public static Moveset parse(ResourceLocation id, JsonElement json) {
        return Moveset.CODEC.parse(JsonOps.INSTANCE, json)
                .getOrThrow(msg -> new IllegalArgumentException(msg))
                .withId(id);
    }

    /**
     * Item raw id to moveset kind (animation batch 0 part C): {@code kinds} are the distinct kind strings in first-seen
     * order, {@code items}/{@code kindIndex} the pairs for every item that has a moveset, in item id order.
     */
    public record KindTable(List<String> kinds, int[] items, int[] kindIndex) {
    }

    private static volatile KindTable kindTable;

    /**
     * The kind table, built once per data load and cached (one walk over {@link BuiltInRegistries#ITEM}, resolving each
     * item against the loaded movesets without touching the per-item cache). Cleared when the data or the tags change.
     */
    public static KindTable kindTable() {
        KindTable t = kindTable;
        if (t != null) {
            return t;
        }
        List<String> kinds = new ArrayList<>();
        java.util.ArrayList<int[]> pairs = new java.util.ArrayList<>();
        Collection<Moveset> candidates = all.values();
        if (!candidates.isEmpty()) {
            for (Item item : BuiltInRegistries.ITEM) {
                Optional<Moveset> m = resolve(item, candidates);
                if (m.isEmpty()) {
                    continue;
                }
                int k = kinds.indexOf(m.get().kind());
                if (k < 0) {
                    k = kinds.size();
                    kinds.add(m.get().kind());
                }
                pairs.add(new int[] {BuiltInRegistries.ITEM.getId(item), k});
            }
        }
        int[] items = new int[pairs.size()];
        int[] idx = new int[pairs.size()];
        for (int i = 0; i < items.length; i++) {
            items[i] = pairs.get(i)[0];
            idx[i] = pairs.get(i)[1];
        }
        t = new KindTable(List.copyOf(kinds), items, idx);
        kindTable = t;
        return t;
    }

    /** Replaces the loaded set and clears the per-item cache (the reload listener calls this). */
    public static void publish(Map<ResourceLocation, Moveset> movesets) {
        all = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(movesets));
        CACHE.clear();
        kindTable = null;
        StrikeTable.clear();
        dev.movingcastle.castlelib.combat.hitstun.StunProfile.clear();
    }

    /** Clears the per-item cache (tags changed). */
    public static void clearCache() {
        CACHE.clear();
        kindTable = null;
        StrikeTable.clear();
    }

    /**
     * The strike spec of the stack's item (W, D, hold, steer limit, smash wind-up), or empty where no moveset covers it.
     * Computed once per data load (class movesets by their reference item, others per item); never by the held stack's
     * enchantments or the wielder's attributes. Server side; the client reads the synced table.
     */
    public static Optional<StrikeSpec> strike(ItemStack stack) {
        return StrikeTable.of(stack);
    }

    /** Entries in the per-item cache (tests). */
    public static int cacheSize() {
        return CACHE.size();
    }

    /** One line per file the last reload refused ({@code <id>: <reason>}). */
    public static List<String> lastErrors() {
        return lastErrors;
    }

    /** Where the length rule's constants live: {@code data/castlelib/castlelib/strike_rules.json}. */
    public static final ResourceLocation STRIKE_RULES = ResourceLocation.fromNamespaceAndPath("castlelib", "castlelib/strike_rules.json");

    private static StrikeRules.Params readStrikeRules(ResourceManager rm) {
        try {
            var res = rm.getResource(STRIKE_RULES);
            if (res.isEmpty()) {
                return StrikeRules.Params.DEFAULT;
            }
            try (var reader = res.get().openAsReader()) {
                return StrikeRules.Params.fromJson(com.google.gson.JsonParser.parseReader(reader));
            }
        } catch (java.io.IOException | RuntimeException e) {
            LOG.warn("Castle Lib: strike_rules.json ignored: {}", e.getMessage());
            return StrikeRules.Params.DEFAULT;
        }
    }

    /** The reload listener: decodes every file, one WARN per bad file, then publishes. */
    static final class Listener extends SimpleJsonResourceReloadListener {
        Listener() {
            super(new Gson(), DIRECTORY);
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager rm, ProfilerFiller profiler) {
            Map<ResourceLocation, Moveset> loaded = new LinkedHashMap<>();
            List<String> errors = new ArrayList<>();
            files.keySet().stream().sorted(Comparator.comparing(ResourceLocation::toString)).forEach(id -> {
                try {
                    loaded.put(id, parse(id, files.get(id)));
                } catch (RuntimeException e) {
                    errors.add(id + ": " + e.getMessage());
                    LOG.warn("Castle Lib: moveset {} ignored: {}", id, e.getMessage());
                }
            });
            lastErrors = List.copyOf(errors);
            StrikeRules.publish(readStrikeRules(rm));
            publish(loaded);
            LOG.info("Castle Lib: {} weapon movesets loaded ({} refused)", loaded.size(), errors.size());
        }
    }
}
