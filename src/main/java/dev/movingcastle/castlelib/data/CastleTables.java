package dev.movingcastle.castlelib.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.conditions.ConditionalOps;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Patchable data tables (lq-195 part 2; the idea is from another modder's library, the design and code are Castle Lib's own).
 * A mod calls {@link #register} from its constructor; the table then reads {@code data/<ns>/<path>/**.json} at every server
 * reload. Server side only: there is no client sync in this part.
 *
 * <p>Files: a plain file is a base entry keyed by its file id (the higher pack wins whole; a higher file whose
 * {@code neoforge:conditions} fail is skipped and the next lower one is used). A file with
 * {@code "castlelib:patch": "<entry id>"} patches that entry after all bases are read, in pack order then file id, by
 * {@link TableMerge}. A patch to a missing entry logs one WARN and is skipped. A bad entry (decode failure) logs one WARN and
 * is skipped; a reload never fails because of a table.
 *
 * <p>Cost: nothing is registered with the game until the first table exists, and then one reload listener serves all tables.
 */
public final class CastleTables {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib_tables");
    private static final List<CastleTable<?>> TABLES = new ArrayList<>();
    private static boolean hooked;

    private CastleTables() {
    }

    /** Registers a table. Call before the server's reload listeners are gathered (a mod constructor is fine). */
    public static synchronized <T> CastleTable<T> register(ResourceLocation id, String path, Codec<T> codec) {
        for (CastleTable<?> t : TABLES) {
            if (t.id.equals(id)) {
                throw new IllegalStateException("castle table registered twice: " + id);
            }
        }
        CastleTable<T> table = new CastleTable<>(id, path, codec);
        TABLES.add(table);
        if (!hooked) {
            hooked = true;
            NeoForge.EVENT_BUS.addListener(CastleTables::onAddListeners);
        }
        return table;
    }

    private static void onAddListeners(AddReloadListenerEvent event) {
        List<CastleTable<?>> copy;
        synchronized (CastleTables.class) {
            copy = List.copyOf(TABLES);
        }
        event.addListener(new Listener(copy));
    }

    private record Patch(int pack, ResourceLocation file, ResourceLocation target, JsonObject json) {
    }

    private static final class Listener extends SimplePreparableReloadListener<List<CastleTable.Snapshot<?>>> {
        private final List<CastleTable<?>> tables;

        Listener(List<CastleTable<?>> tables) {
            this.tables = tables;
        }

        @Override
        protected List<CastleTable.Snapshot<?>> prepare(ResourceManager rm, ProfilerFiller profiler) {
            ConditionalOps<JsonElement> ops = makeConditionalOps();
            Map<String, Integer> packIndex = new HashMap<>();
            List<PackResources> packs = rm.listPacks().toList();
            for (int i = 0; i < packs.size(); i++) {
                packIndex.put(packs.get(i).packId(), i);
            }
            List<CastleTable.Snapshot<?>> out = new ArrayList<>(tables.size());
            for (CastleTable<?> table : tables) {
                out.add(load(table, rm, ops, packIndex));
            }
            return out;
        }

        @Override
        protected void apply(List<CastleTable.Snapshot<?>> snapshots, ResourceManager rm, ProfilerFiller profiler) {
            for (int i = 0; i < tables.size(); i++) {
                tables.get(i).publish(snapshots.get(i));
            }
        }
    }

    private static <T> CastleTable.Snapshot<T> load(CastleTable<T> table, ResourceManager rm, ConditionalOps<JsonElement> ops,
            Map<String, Integer> packIndex) {
        List<String> warnings = new ArrayList<>();
        FileToIdConverter converter = FileToIdConverter.json(table.path);
        Map<ResourceLocation, List<Resource>> files = converter.listMatchingResourceStacks(rm);
        Map<ResourceLocation, JsonObject> bases = new TreeMap<>();
        List<Patch> patches = new ArrayList<>();
        for (Map.Entry<ResourceLocation, List<Resource>> file : files.entrySet()) {
            List<Resource> stack = file.getValue();
            for (int i = stack.size() - 1; i >= 0; i--) {
                Resource resource = stack.get(i);
                JsonObject json;
                try (Reader reader = resource.openAsReader()) {
                    JsonElement parsed = JsonParser.parseReader(reader);
                    if (!parsed.isJsonObject()) {
                        warn(warnings, table, "{} is not a JSON object, skipped", file.getKey());
                        break;
                    }
                    json = parsed.getAsJsonObject();
                    if (json.has(TableMerge.CONDITIONS) && !ICondition.conditionsMatched(ops, json)) {
                        continue; // gated off: the next lower pack's file may still apply
                    }
                } catch (Exception e) {
                    warn(warnings, table, "{} unreadable ({}), skipped", file.getKey(), e.toString());
                    break;
                }
                ResourceLocation entryId = converter.fileToId(file.getKey());
                if (json.has(TableMerge.PATCH)) {
                    ResourceLocation target = ResourceLocation.tryParse(json.get(TableMerge.PATCH).isJsonPrimitive()
                            ? json.get(TableMerge.PATCH).getAsString() : "");
                    if (target == null) {
                        warn(warnings, table, "{} has a bad {} value, skipped", file.getKey(), TableMerge.PATCH);
                    } else {
                        patches.add(new Patch(packIndex.getOrDefault(resource.sourcePackId(), 0), entryId, target, json));
                    }
                } else {
                    bases.put(entryId, TableMerge.stripKeys(json));
                }
                break;
            }
        }
        patches.sort(Comparator.<Patch>comparingInt(Patch::pack).thenComparing(Patch::file));
        for (Patch patch : patches) {
            JsonObject target = bases.get(patch.target);
            if (target == null) {
                warn(warnings, table, "patch {} targets missing entry {}, skipped", patch.file, patch.target);
                continue;
            }
            bases.put(patch.target, TableMerge.apply(target, patch.json));
        }
        Map<ResourceLocation, T> decoded = new LinkedHashMap<>();
        for (Map.Entry<ResourceLocation, JsonObject> e : bases.entrySet()) {
            DataResult<T> result = table.codec.parse(ops, e.getValue());
            var value = result.resultOrPartial(err -> { });
            if (result.error().isPresent() || value.isEmpty()) {
                warn(warnings, table, "entry {} (file {}) does not decode ({}), skipped", e.getKey(),
                        converter.idToFile(e.getKey()), result.error().map(DataResult.Error::message).orElse("empty"));
            } else {
                decoded.put(e.getKey(), value.get());
            }
        }
        return new CastleTable.Snapshot<>(java.util.Collections.unmodifiableMap(decoded), List.copyOf(warnings));
    }

    private static void warn(List<String> warnings, CastleTable<?> table, String format, Object... args) {
        String line = "table " + table.id + ": " + org.slf4j.helpers.MessageFormatter.arrayFormat(format, args).getMessage();
        warnings.add(line);
        LOG.warn(line);
    }
}
