package dev.movingcastle.castlelib.compat.stream;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.movingcastle.castlelib.compat.stream.dt.DtPlanting;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The tree tiers of the Axe of the Stream, from {@code data/<ns>/castlelib/stream_tiers/*.json} (server data reload).
 * File shape: {@code {"tiers": {"<name>": <replant vis>}, "entries": [ {"species"|"item": id, "species": id, "tier": name} ]}}:
 * {@code {species, tier}} sets a species' tier; {@code {item, species}} maps a sapling or seed item to a species;
 * {@code {item, tier}} sets the tier of a non-DT sapling item. Files apply in id order, later rows win. Unknown = plain.
 * Names no Dynamic Trees type: species are ids, resolved in {@code dt/DtPlanting}.
 */
public final class StreamTiers {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib/stream");
    public static final String DIRECTORY = "castlelib/stream_tiers";
    public static final String PLAIN = "plain";

    /** Replant vis per tier when no file names the tier (the ledger's table, user-settled 2026-12-03). */
    private static final Map<String, Float> DEFAULT_VIS = Map.of(PLAIN, 1.0F, "witch_wood", 3.0F, "bases", 5.0F, "greatwood", 8.0F,
            "bases_nether", 10.0F, "bases_ender", 16.0F, "silverwood", 20.0F);

    private record Data(Map<ResourceLocation, String> speciesTier, Map<ResourceLocation, ResourceLocation> itemSpecies,
                        Map<ResourceLocation, String> itemTier, Map<String, Float> tierVis,
                        Map<ResourceLocation, ResourceLocation> logSapling) {
    }

    private static volatile Data data = new Data(Map.of(), Map.of(), Map.of(), DEFAULT_VIS, Map.of());

    /** The sapling item of a non-Dynamic-Trees tree, by its log block id (rows {@code {"log", "sapling"}}); empty when no row names it. */
    public static Optional<ResourceLocation> saplingForLog(ResourceLocation logId) {
        return Optional.ofNullable(data.logSapling.get(logId));
    }

    private StreamTiers() {
    }

    public static void onAddListeners(AddReloadListenerEvent event) {
        event.addListener(new Listener());
    }

    public static String tierOf(ResourceLocation speciesId) {
        return data.speciesTier.getOrDefault(speciesId, PLAIN);
    }

    /** Tier of a stack: its own item row, else its species' tier, else plain. */
    public static String tierOf(ItemStack stack) {
        ResourceLocation item = BuiltInRegistries.ITEM.getKey(stack.getItem());
        String own = data.itemTier.get(item);
        if (own != null) {
            return own;
        }
        return speciesForItem(stack).map(StreamTiers::tierOf).orElse(PLAIN);
    }

    public static float replantVis(String tier) {
        Float v = data.tierVis.get(tier);
        return v != null ? v : DEFAULT_VIS.getOrDefault(tier, 1.0F);
    }

    /** Tending: one step of growth costs an eighth of the replant (design, "Numbers fixed"). */
    public static float tendStepVis(String tier) {
        return replantVis(tier) / 8.0F;
    }

    /** The species a sapling or seed stack stands for: the tier files' item map first, then Dynamic Trees (seed, then its sapling map). */
    public static Optional<ResourceLocation> speciesForItem(ItemStack stack) {
        if (stack.isEmpty()) {
            return Optional.empty();
        }
        ResourceLocation mapped = data.itemSpecies.get(BuiltInRegistries.ITEM.getKey(stack.getItem()));
        if (mapped != null) {
            return Optional.of(mapped);
        }
        return StreamGate.dtLoaded() ? DtPlanting.speciesIdOfItem(stack) : Optional.empty();
    }

    /** Every species id the loaded files name (tests, tools). */
    public static Map<ResourceLocation, String> speciesRows() {
        return data.speciesTier;
    }

    public static Map<ResourceLocation, ResourceLocation> itemRows() {
        return data.itemSpecies;
    }

    static final class Listener extends SimpleJsonResourceReloadListener {
        Listener() {
            super(new Gson(), DIRECTORY);
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager rm, ProfilerFiller profiler) {
            Map<ResourceLocation, String> speciesTier = new HashMap<>();
            Map<ResourceLocation, ResourceLocation> itemSpecies = new HashMap<>();
            Map<ResourceLocation, String> itemTier = new HashMap<>();
            Map<String, Float> tierVis = new HashMap<>(DEFAULT_VIS);
            Map<ResourceLocation, ResourceLocation> logSapling = new HashMap<>();
            files.keySet().stream().sorted().forEach(id -> {
                try {
                    JsonObject root = files.get(id).getAsJsonObject();
                    if (root.has("tiers")) {
                        root.getAsJsonObject("tiers").entrySet().forEach(e -> tierVis.put(e.getKey(), e.getValue().getAsFloat()));
                    }
                    if (root.has("entries")) {
                        for (JsonElement el : root.getAsJsonArray("entries")) {
                            JsonObject o = el.getAsJsonObject();
                            String tier = o.has("tier") ? o.get("tier").getAsString() : null;
                            ResourceLocation species = o.has("species") ? ResourceLocation.parse(o.get("species").getAsString()) : null;
                            if (o.has("log") && o.has("sapling")) {
                                logSapling.put(ResourceLocation.parse(o.get("log").getAsString()), ResourceLocation.parse(o.get("sapling").getAsString()));
                            } else if (o.has("item")) {
                                ResourceLocation item = ResourceLocation.parse(o.get("item").getAsString());
                                if (species != null) {
                                    itemSpecies.put(item, species);
                                }
                                if (tier != null) {
                                    itemTier.put(item, tier);
                                }
                            } else if (species != null && tier != null) {
                                speciesTier.put(species, tier);
                            } else {
                                LOG.warn("Castle Lib: stream tier row in {} ignored: {}", id, o);
                            }
                        }
                    }
                } catch (RuntimeException e) {
                    LOG.warn("Castle Lib: stream tier file {} ignored: {}", id, e.getMessage());
                }
            });
            data = new Data(Map.copyOf(speciesTier), Map.copyOf(itemSpecies), Map.copyOf(itemTier), Map.copyOf(tierVis), Map.copyOf(logSapling));
            LOG.info("Castle Lib: stream tiers loaded ({} species, {} item rows)", speciesTier.size(), itemSpecies.size() + itemTier.size());
        }
    }
}
