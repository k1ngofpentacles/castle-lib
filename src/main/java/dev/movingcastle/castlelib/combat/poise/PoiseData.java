package dev.movingcastle.castlelib.combat.poise;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.combat.CombatHooks;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.tags.TagKey;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Mob poise maxima from data (docs/design/castle-lib-combat.md section 3a): reload listener {@code castlelib:poise} reads
 * {@code data/<ns>/castlelib/poise/*.json}, each {@code {"entity": "<id>" | "#<tag>", "max": n}} or a list of such.
 * An exact id wins over a tag; among tags the first match in load order wins (later files of the same id replace earlier
 * ones). Results are cached per entity type until the next reload or tag update (tags are bound after reload listeners,
 * so they are resolved at lookup, never at apply). Unnamed mobs get the size default.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class PoiseData {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib_poise");

    /** Size default: bounding box volume x this, clamped (GUESS, card C-1). */
    public static final double SIZE_FACTOR = 20.0;
    public static final double SIZE_MIN = 10.0;
    public static final double SIZE_MAX = 200.0;

    private record TagEntry(TagKey<EntityType<?>> tag, double max) {
    }

    /**
     * What a staggered entity may not do, from a {@code "stagger"} block in any poise data file (shipped in
     * {@code castlelib:castlelib/poise/rules.json}; later files in id order override single keys). The default is the
     * built behaviour: melee blocked only. PROVISIONAL(C-4): the council's rule replaces the data, not the code.
     */
    public record StaggerRules(boolean blockMelee, boolean blockUse, boolean blockProjectileLaunch) {
        public static final StaggerRules DEFAULT = new StaggerRules(true, false, false);

        StaggerRules merge(JsonObject o) {
            return new StaggerRules(flag(o, "block_melee", blockMelee), flag(o, "block_use", blockUse),
                    flag(o, "block_projectile_launch", blockProjectileLaunch));
        }

        private static boolean flag(JsonObject o, String key, boolean fallback) {
            return o.has(key) ? o.get(key).getAsBoolean() : fallback;
        }
    }

    private static volatile StaggerRules rules = StaggerRules.DEFAULT;
    private static volatile Map<ResourceLocation, Double> byId = Map.of();
    private static volatile List<TagEntry> byTag = List.of();
    /** Server thread only. */
    private static final Map<EntityType<?>, Double> CACHE = new IdentityHashMap<>();

    private PoiseData() {
    }

    /** The {@link CombatHooks#setPoiseMax} function: players {@link CombatHooks#PLAYER_POISE}, mobs by data or size. */
    public static double maxFor(LivingEntity e) {
        if (e instanceof Player) {
            return CombatHooks.PLAYER_POISE;
        }
        return maxFor(e.getType());
    }

    public static double maxFor(EntityType<?> type) {
        synchronized (CACHE) {
            Double cached = CACHE.get(type);
            if (cached != null) {
                return cached;
            }
            double v = resolve(type);
            CACHE.put(type, v);
            return v;
        }
    }

    /** The stagger rules from data (the default until the first reload). */
    public static StaggerRules staggerRules() {
        return rules;
    }

    /** True when a data file names this type (by id or tag). */
    public static boolean named(EntityType<?> type) {
        return lookup(type) != null;
    }

    private static Double lookup(EntityType<?> type) {
        Double v = byId.get(EntityType.getKey(type));
        if (v != null) {
            return v;
        }
        for (TagEntry t : byTag) {
            if (type.is(t.tag())) {
                return t.max();
            }
        }
        return null;
    }

    private static double resolve(EntityType<?> type) {
        Double v = lookup(type);
        return v != null ? v : sizeDefault(type);
    }

    /** Bounding box volume x {@link #SIZE_FACTOR}, clamped to {@link #SIZE_MIN}..{@link #SIZE_MAX} (GUESS). */
    public static double sizeDefault(EntityType<?> type) {
        EntityDimensions d = type.getDimensions();
        double volume = (double) d.width() * d.width() * d.height();
        return Math.max(SIZE_MIN, Math.min(SIZE_MAX, volume * SIZE_FACTOR));
    }

    private static void clearCache() {
        synchronized (CACHE) {
            CACHE.clear();
        }
    }

    @SubscribeEvent
    public static void onAddListeners(AddReloadListenerEvent event) {
        event.addListener(new Listener());
    }

    @SubscribeEvent
    public static void onTagsUpdated(TagsUpdatedEvent event) {
        clearCache();
    }

    /** Parses one file's JSON into the two maps; bad entries are skipped with one WARN each. */
    static void parse(JsonElement json, ResourceLocation source, Map<ResourceLocation, Double> ids, List<TagEntry> tags,
                      StaggerRules[] rulesOut) {
        if (json.isJsonArray()) {
            for (JsonElement e : json.getAsJsonArray()) {
                parse(e, source, ids, tags, rulesOut);
            }
            return;
        }
        if (!json.isJsonObject()) {
            LOG.warn("poise {}: expected an object or a list, got {}", source, json);
            return;
        }
        JsonObject o = json.getAsJsonObject();
        if (o.has("stagger")) {
            try {
                rulesOut[0] = rulesOut[0].merge(o.getAsJsonObject("stagger"));
            } catch (RuntimeException ex) {
                LOG.warn("poise {}: bad stagger block {} ({})", source, o, ex.toString());
            }
            if (!o.has("entity")) {
                return;
            }
        }
        try {
            String entity = o.get("entity").getAsString();
            double max = o.get("max").getAsDouble();
            if (!(max > 0.0)) {
                LOG.warn("poise {}: max must be positive in {}", source, o);
                return;
            }
            if (entity.startsWith("#")) {
                TagKey<EntityType<?>> tag = TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.parse(entity.substring(1)));
                tags.removeIf(t -> t.tag().equals(tag));
                tags.add(new TagEntry(tag, max));
            } else {
                ids.put(ResourceLocation.parse(entity), max);
            }
        } catch (RuntimeException ex) {
            LOG.warn("poise {}: bad entry {} ({})", source, o, ex.toString());
        }
    }

    private static final class Listener extends SimpleJsonResourceReloadListener {
        Listener() {
            super(new Gson(), "castlelib/poise");
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> map, ResourceManager rm, ProfilerFiller profiler) {
            Map<ResourceLocation, Double> ids = new HashMap<>();
            List<TagEntry> tags = new ArrayList<>();
            StaggerRules[] r = {StaggerRules.DEFAULT};
            map.keySet().stream().sorted().forEach(file -> parse(map.get(file), file, ids, tags, r));
            byId = Map.copyOf(ids);
            byTag = List.copyOf(tags);
            rules = r[0];
            clearCache();
            LOG.debug("poise data: {} ids, {} tags from {} files", ids.size(), tags.size(), map.size());
        }
    }
}
