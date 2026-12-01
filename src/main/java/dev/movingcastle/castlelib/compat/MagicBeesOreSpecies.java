package dev.movingcastle.castlelib.compat;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import dev.movingcastle.castlelib.fixes.CastleLibFixes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.tags.TagKey;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Magic Bees 1.0.5 drops its ore-output bee species (silver: tag {@code c:nuggets/silver}) from Forestry's species reload
 * when the tag looks empty, and Forestry's reload listener runs before the reload's tags are bound. When the tags are
 * bound (TagsUpdatedEvent, server data load) this re-applies the kept species map to Forestry's bee species manager, so
 * Magic Bees' own patch runs again with bound tags, then rebuilds the mutations. All by reflection; nothing happens when
 * nothing is missing. Registered only when both mods are present.
 */
public final class MagicBeesOreSpecies {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static final TagKey<Item> SILVER_NUGGET = TagKey.create(Registries.ITEM, ResourceLocation.parse("c:nuggets/silver"));

    /** The proof record: what the tag looked like when species loaded, what was missing, what came back. */
    public record Report(boolean tagPresentAtSpeciesLoad, int tagSizeAtSpeciesLoad, List<String> missing,
                         List<String> restored, String error) {
    }

    private static volatile Report last = new Report(false, 0, List.of(), List.of(), null);
    private static volatile Map<ResourceLocation, JsonElement> keptMap;
    private static volatile ResourceManager keptResources;
    private static volatile RecipeManager keptRecipes;
    private static volatile boolean tagPresent;
    private static volatile int tagSize;

    private MagicBeesOreSpecies() {
    }

    public static Report lastReport() {
        return last;
    }

    @SubscribeEvent
    public static void onAddListeners(AddReloadListenerEvent event) {
        if (!CastleLibFixes.magicBeesOreSpecies()) return;
        keptRecipes = event.getServerResources().getRecipeManager();
        event.addListener(new Capture());
    }

    private static final class Capture extends SimpleJsonResourceReloadListener {
        Capture() {
            super(new Gson(), "bee_species");
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> map, ResourceManager rm, ProfilerFiller profiler) {
            boolean has = false;
            for (ResourceLocation id : map.keySet()) {
                if (id.getNamespace().equals("magicbees")) {
                    has = true;
                    break;
                }
            }
            keptMap = has ? new HashMap<>(map) : null;
            keptResources = has ? rm : null;
            var tag = BuiltInRegistries.ITEM.getTag(SILVER_NUGGET);
            tagPresent = tag.isPresent();
            tagSize = tag.map(n -> n.size()).orElse(0);
        }
    }

    @SubscribeEvent
    public static void onTags(TagsUpdatedEvent event) {
        if (event.getUpdateCause() != TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) return;
        Map<ResourceLocation, JsonElement> kept = keptMap;
        ResourceManager rm = keptResources;
        RecipeManager recipes = keptRecipes;
        keptMap = null;
        keptResources = null;
        keptRecipes = null;
        if (kept == null || rm == null) return;
        String where = "init";
        try {
            where = "BeeSpeciesManager.INSTANCE";
            Class<?> mgrClass = Class.forName("forestry.apiculture.bees.genetics.BeeSpeciesManager");
            Object mgr = mgrClass.getField("INSTANCE").get(null);
            where = "SpeciesManager.getDefinitions";
            Map<?, ?> defs = (Map<?, ?>) mgrClass.getMethod("getDefinitions").invoke(mgr);
            where = "BeeSpeciesRuntimePatcher.resourceSpeciesAvailable";
            Class<?> patcher = Class.forName("eu.dsix.magicbees.forestry.BeeSpeciesRuntimePatcher");
            Method avail = patcher.getMethod("resourceSpeciesAvailable", String.class);
            where = "BeeSpeciesRuntimePatcher.hasRuntimeSpecialties";
            Method oreSpecies = patcher.getMethod("hasRuntimeSpecialties", String.class);
            // Magic Bees' own "optional line whose mod is absent" check, with the loadout built as its mixin builds it
            // (thaumaturge, thermal_foundation, botania, ae2, showAllBees; the last does not affect this check).
            where = "BeeSpeciesRuntimePatcher.inactiveOptional";
            Class<?> loadoutClass = Class.forName("eu.dsix.magicbees.forestry.BeeSpeciesRuntimePatcher$Loadout");
            var mods = net.neoforged.fml.ModList.get();
            Object loadout = loadoutClass.getConstructor(boolean.class, boolean.class, boolean.class, boolean.class, boolean.class)
                    .newInstance(mods.isLoaded("thaumaturge"), mods.isLoaded("thermal_foundation"), mods.isLoaded("botania"),
                            mods.isLoaded("ae2"), false);
            Method inactive = patcher.getDeclaredMethod("inactiveOptional", String.class, loadoutClass);
            inactive.setAccessible(true);
            List<String> missing = new ArrayList<>();
            for (ResourceLocation id : kept.keySet()) {
                if (!id.getNamespace().equals("magicbees") || defs.containsKey(id)) continue;
                // Only ore-output species that Magic Bees meant to keep: optional lines of absent mods are dropped on purpose.
                if (!(Boolean) oreSpecies.invoke(null, id.getPath())) continue;
                if ((Boolean) inactive.invoke(null, id.getPath(), loadout)) continue;
                if ((Boolean) avail.invoke(null, id.getPath())) missing.add(id.toString());
            }
            if (missing.isEmpty()) {
                last = new Report(tagPresent, tagSize, List.of(), List.of(), null);
                return;
            }
            where = "SpeciesManager.apply";
            Method apply = Class.forName("forestry.core.engine.genetics.SpeciesManager")
                    .getDeclaredMethod("apply", Map.class, ResourceManager.class, ProfilerFiller.class);
            apply.setAccessible(true);
            apply.invoke(mgr, new HashMap<>(kept), rm, InactiveProfiler.INSTANCE);
            where = "GeneticsReloadHandler.rebuildMutations";
            if (recipes != null) {
                Class.forName("forestry.core.engine.genetics.GeneticsReloadHandler")
                        .getMethod("rebuildMutations", RecipeManager.class).invoke(null, recipes);
            }
            Map<?, ?> after = (Map<?, ?>) mgrClass.getMethod("getDefinitions").invoke(mgr);
            TreeSet<String> restored = new TreeSet<>();
            for (String m : missing) if (after.containsKey(ResourceLocation.parse(m))) restored.add(m);
            last = new Report(tagPresent, tagSize, List.copyOf(missing), List.copyOf(restored), null);
            LOGGER.info("[castlelib] Magic Bees species restored after tags were bound: {}", String.join(", ", restored));
        } catch (Throwable t) {
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            LOGGER.warn("[castlelib] Magic Bees ore species compat failed at {}: {}", where, c.toString());
            last = new Report(tagPresent, tagSize, List.of(), List.of(), where + ": " + c);
        }
    }
}
