package dev.movingcastle.castlelib.physiology.consume;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import dev.movingcastle.castlelib.CastleLib;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

/**
 * The magic costs table (part 2c1 ships the reader only, no rows; design §7.1): {@code data/<ns>/castlelib/magic_costs/*.json},
 * one row per magic kind ({@code kind}, {@code fatigue}, {@code reserve}, {@code hunger}; non-negative). Nothing reads it yet
 * (2c3). Lenient: a bad row is one WARN; a kind listed twice keeps the later row.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class MagicCosts {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib_magic_costs");
    public static final String FOLDER = "castlelib/magic_costs";

    public record MagicCost(String kind, double fatigue, double reserve, double hunger) {
    }

    public record Report(int rows, List<String> warnings) {
    }

    private static volatile Map<String, MagicCost> byKind = Map.of();
    private static volatile Report report = new Report(0, List.of());

    private MagicCosts() {
    }

    /** The row of a kind, or null. */
    public static MagicCost forKind(String kind) {
        return kind == null ? null : byKind.get(kind);
    }

    public static Report lastReport() {
        return report;
    }

    @SubscribeEvent
    public static void onAddListeners(AddReloadListenerEvent event) {
        event.addListener(new Listener());
    }

    private static void warn(List<String> warnings, ResourceLocation file, String what) {
        String line = file + ": " + what;
        warnings.add(line);
        LOG.warn("magic_costs {}", line);
    }

    static void parse(JsonElement el, ResourceLocation file, Map<String, MagicCost> into, List<String> warnings) {
        if (el.isJsonArray()) {
            for (JsonElement e : el.getAsJsonArray()) {
                parse(e, file, into, warnings);
            }
            return;
        }
        if (!el.isJsonObject() || !el.getAsJsonObject().has("kind")) {
            warn(warnings, file, "a row needs an object with kind, skipped");
            return;
        }
        JsonObject o = el.getAsJsonObject();
        try {
            String kind = o.get("kind").getAsString();
            MagicCost c = new MagicCost(kind, value(o, "fatigue"), value(o, "reserve"), value(o, "hunger"));
            into.put(kind, c);
        } catch (RuntimeException ex) {
            warn(warnings, file, "bad row (" + ex.getMessage() + "), skipped");
        }
    }

    private static double value(JsonObject o, String field) {
        if (!o.has(field)) {
            return 0.0;
        }
        double v = o.get(field).getAsDouble();
        if (v < 0 || Double.isNaN(v)) {
            throw new IllegalArgumentException(field + " must not be negative");
        }
        return v;
    }

    private static final class Listener extends SimpleJsonResourceReloadListener {
        Listener() {
            super(new Gson(), FOLDER);
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> map, ResourceManager rm, ProfilerFiller profiler) {
            Map<String, MagicCost> rows = new HashMap<>();
            List<String> warnings = new ArrayList<>();
            var ops = makeConditionalOps();
            map.keySet().stream().sorted().forEach(file -> {
                // part 2c2: a file conditioned on an absent mod loads no rows and warns nothing
                ConditionalRows.Result r = ConditionalRows.rows(map.get(file), ops);
                if (r.problem() != null) {
                    warn(warnings, file, r.problem());
                } else if (r.rows() != null) {
                    parse(r.rows(), file, rows, warnings);
                }
            });
            byKind = Map.copyOf(rows);
            report = new Report(rows.size(), List.copyOf(warnings));
        }
    }
}
