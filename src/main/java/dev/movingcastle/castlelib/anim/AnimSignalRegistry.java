package dev.movingcastle.castlelib.anim;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The server's animation signal table (animation batch 0 part C): reload listener over
 * {@code data/<ns>/castlelib/anim_signals/**.json} ({@code {"tell": bool, "hold": bool, "cancels": [layer...], "max_ticks": int}};
 * a field starting with an underscore is a note and ignored). A file is parsed strictly: a bad value, an unknown field or an
 * unknown {@code cancels} layer refuses that file with one WARN. The index table is the ids sorted ({@link String} order of
 * {@code ns:path}); it is sent at login and after {@code /reload}, so the wire carries an index and never a string.
 * Server thread; the published table is an immutable snapshot.
 */
public final class AnimSignalRegistry {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib/anim_signals");
    /** Data directory under {@code data/<ns>/}. */
    public static final String DIRECTORY = "castlelib/anim_signals";

    /** An immutable snapshot: ids sorted, defs by index. */
    public record Table(List<ResourceLocation> ids, List<AnimSignalDef> defs, Map<ResourceLocation, Integer> index) {
        public static final Table EMPTY = new Table(List.of(), List.of(), Map.of());

        public static Table of(Map<ResourceLocation, AnimSignalDef> defs) {
            TreeMap<String, AnimSignalDef> sorted = new TreeMap<>();
            for (AnimSignalDef d : defs.values()) sorted.put(d.id().toString(), d);
            List<ResourceLocation> ids = new ArrayList<>();
            List<AnimSignalDef> list = new ArrayList<>();
            Map<ResourceLocation, Integer> idx = new HashMap<>();
            for (AnimSignalDef d : sorted.values()) {
                idx.put(d.id(), ids.size());
                ids.add(d.id());
                list.add(d);
            }
            return new Table(List.copyOf(ids), List.copyOf(list), Map.copyOf(idx));
        }
    }

    private static volatile Table table = Table.EMPTY;
    private static volatile List<String> lastErrors = List.of();

    private AnimSignalRegistry() {
    }

    /** The index of the signal id, or -1. */
    public static int index(ResourceLocation id) {
        Integer i = table.index().get(id);
        return i == null ? -1 : i;
    }

    /** The def at an index, or null when out of range. */
    public static AnimSignalDef def(int index) {
        List<AnimSignalDef> d = table.defs();
        return index >= 0 && index < d.size() ? d.get(index) : null;
    }

    public static AnimSignalDef def(ResourceLocation id) {
        return def(index(id));
    }

    public static int size() {
        return table.defs().size();
    }

    public static Table table() {
        return table;
    }

    /** One line per file the last reload refused ({@code <id>: <reason>}). */
    public static List<String> lastErrors() {
        return lastErrors;
    }

    /** Replaces the table (the reload listener; tests put a fixture in and restore the old one). */
    public static void publish(Table t) {
        table = t;
    }

    private static final Set<String> FIELDS = Set.of("tell", "hold", "cancels", "max_ticks");

    /** Parses one file strictly; throws {@link IllegalArgumentException} naming the field on bad data. */
    public static AnimSignalDef parse(ResourceLocation id, JsonElement json) {
        if (json == null || !json.isJsonObject()) throw new IllegalArgumentException("not an object");
        JsonObject o = json.getAsJsonObject();
        for (String k : o.keySet()) {
            if (k.startsWith("_")) continue;
            if (!FIELDS.contains(k)) throw new IllegalArgumentException("unknown field " + k);
        }
        boolean tell = bool(o, "tell");
        boolean hold = bool(o, "hold");
        List<AnimClipDef.Layer> cancels = new ArrayList<>();
        if (o.has("cancels")) {
            if (!o.get("cancels").isJsonArray()) throw new IllegalArgumentException("field cancels: not an array");
            JsonArray a = o.getAsJsonArray("cancels");
            for (JsonElement e : a) {
                if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("field cancels: not a string");
                AnimClipDef.Layer l = AnimSignalDef.layerById(e.getAsString());
                if (l == null) throw new IllegalArgumentException("field cancels: unknown layer " + e.getAsString());
                if (!cancels.contains(l)) cancels.add(l);
            }
        }
        int max = 200;
        if (o.has("max_ticks")) {
            JsonElement m = o.get("max_ticks");
            if (!m.isJsonPrimitive() || !m.getAsJsonPrimitive().isNumber() || m.getAsDouble() != Math.rint(m.getAsDouble())) {
                throw new IllegalArgumentException("field max_ticks: not an integer");
            }
            max = m.getAsInt();
            if (max < 1 || max > AnimSignalDef.MAX_MAX_TICKS) throw new IllegalArgumentException("field max_ticks: " + max + " outside 1.." + AnimSignalDef.MAX_MAX_TICKS);
        }
        return new AnimSignalDef(id, tell, hold, cancels, max);
    }

    private static boolean bool(JsonObject o, String f) {
        if (!o.has(f)) return false;
        JsonElement e = o.get(f);
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("field " + f + ": not a boolean");
        return e.getAsBoolean();
    }

    /** Parses a set of files: a bad file is skipped with one WARN. Returns the published snapshot. */
    public static Table load(Map<ResourceLocation, JsonElement> files, List<String> errors) {
        Map<ResourceLocation, AnimSignalDef> loaded = new HashMap<>();
        files.keySet().stream().sorted(Comparator.comparing(ResourceLocation::toString)).forEach(id -> {
            try {
                loaded.put(id, parse(id, files.get(id)));
            } catch (RuntimeException e) {
                errors.add(id + ": " + e.getMessage());
                LOG.warn("Castle Lib: anim signal {} ignored: {}", id, e.getMessage());
            }
        });
        return Table.of(loaded);
    }

    /** The reload listener {@code data/<ns>/castlelib/anim_signals/**.json}. */
    static final class Listener extends SimpleJsonResourceReloadListener {
        Listener() {
            super(new Gson(), DIRECTORY);
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager rm, ProfilerFiller profiler) {
            List<String> errors = new ArrayList<>();
            Table t = load(files, errors);
            lastErrors = List.copyOf(errors);
            publish(t);
            LOG.info("Castle Lib: {} anim signals loaded ({} refused)", t.defs().size(), errors.size());
        }
    }

    @EventBusSubscriber(modid = CastleLib.MODID)
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void onAddListeners(AddReloadListenerEvent event) {
            event.addListener(new Listener());
        }
    }
}
