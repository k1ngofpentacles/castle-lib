package dev.movingcastle.castlelib.physiology.restore;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.physiology.BodyRestore;
import dev.movingcastle.castlelib.physiology.Physiology;
import dev.movingcastle.castlelib.physiology.consume.ConditionalRows;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;

/**
 * Restoratives (design §7.2, §7.2a; build note "Restoratives"): rows read from {@code data/<ns>/castlelib/restoratives/*.json},
 * each keyed by exactly one of {@code item}, {@code effect}, {@code id} and listing verbs ({@link RestoreVerb}). Item rows fire
 * on {@link LivingEntityUseItemEvent.Finish}, effect rows on {@link MobEffectEvent.Added}, id rows only through
 * {@link #useRestorative} (a brew) or {@link #apply} (another mod's aura, spa or smoke). Rows are resolved to items and
 * effects at reload, so an event for an item with no row costs one identity-map miss. Lenient: an unknown verb, a bad value
 * or a missing item or effect is one WARN and the row is skipped (rows for absent mods do not fail the reload).
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class Restoratives {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib_restoratives");
    public static final String FOLDER = "castlelib/restoratives";

    /** One row: its key as written ({@code item:ns:path} and so on) and its verbs. */
    public record Row(String key, List<RestoreVerb> verbs) {
    }

    /** What the last reload read: rows kept and one line per skipped row. */
    public record Report(int rows, List<String> warnings) {
    }

    private static volatile Map<Item, Row> byItem = Map.of();
    private static volatile Map<MobEffect, Row> byEffect = Map.of();
    private static volatile Map<ResourceLocation, Row> byId = Map.of();
    private static volatile Report report = new Report(0, List.of());
    private static final Set<ResourceLocation> WARNED_KINDS = ConcurrentHashMap.newKeySet();

    private Restoratives() {
    }

    // ---- the public verbs ----

    /**
     * The one brew verb (§7.2a): the row {@code kind} (an {@code id} row) at efficacy {@code share x (1 - lees)}, then the Lees
     * + {@code load} (cap 1) and fatigue + 0.05. When {@code lees + load > 1} the body refuses (USER L-1; "The body will take
     * no more steeping.", action bar; nothing changes). Returns whether the body took it; true when physiology does not apply to the player (nothing refuses a brew
     * then). An unknown kind is one WARN and false.
     */
    public static boolean useRestorative(ServerPlayer player, ResourceLocation kind, double share, double load) {
        Row row = byId.get(kind);
        if (row == null) {
            if (WARNED_KINDS.add(kind)) {
                LOG.warn("useRestorative: no restorative row with id {}", kind);
            }
            return false;
        }
        return BodyRestore.brew(player, row.verbs(), share, load);
    }

    /**
     * Applies the {@code id} row's verbs at full efficacy, with no Lees and no brew fatigue (an area or a ritual: the Ordo
     * aura, the spa; also {@code Body.applyTimed}). Returns false when no such row exists or physiology does not apply.
     */
    public static boolean apply(ServerPlayer player, ResourceLocation id) {
        Row row = byId.get(id);
        if (row == null) {
            if (WARNED_KINDS.add(id)) {
                LOG.warn("apply: no restorative row with id {}", id);
            }
            return false;
        }
        if (!Physiology.applies(player)) {
            return false;
        }
        BodyRestore.apply(player, row.verbs(), 1.0);
        return true;
    }

    /** The row of an item, or null. */
    public static Row forItem(Item item) {
        return byItem.get(item);
    }

    /** The row of an effect, or null. */
    public static Row forEffect(MobEffect effect) {
        return byEffect.get(effect);
    }

    /** The row with this id, or null. */
    public static Row forId(ResourceLocation id) {
        return byId.get(id);
    }

    public static Report lastReport() {
        return report;
    }

    // ---- triggers ----

    @SubscribeEvent
    public static void onItemFinish(LivingEntityUseItemEvent.Finish event) {
        Row row = byItem.get(event.getItem().getItem());
        if (row == null) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer player && Physiology.applies(player)) {
            BodyRestore.apply(player, row.verbs(), 1.0);
        }
    }

    @SubscribeEvent
    public static void onEffectAdded(MobEffectEvent.Added event) {
        Row row = byEffect.get(event.getEffectInstance().getEffect().value());
        if (row == null) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer player && Physiology.applies(player)) {
            BodyRestore.apply(player, row.verbs(), 1.0);
        }
    }

    @SubscribeEvent
    public static void onAddListeners(AddReloadListenerEvent event) {
        event.addListener(new Listener());
    }

    // ---- reading ----

    /** What one reload collects. */
    static final class Collected {
        final Map<Item, Row> items = new IdentityHashMap<>();
        final Map<MobEffect, Row> effects = new IdentityHashMap<>();
        final Map<ResourceLocation, Row> ids = new HashMap<>();
        final List<String> warnings = new ArrayList<>();
        int rows;

        void warn(ResourceLocation file, String what) {
            String line = file + ": " + what;
            warnings.add(line);
            LOG.warn("restoratives {}", line);
        }
    }

    static void parseFile(JsonElement el, ResourceLocation file, Collected c) {
        if (el.isJsonArray()) {
            for (JsonElement e : el.getAsJsonArray()) {
                parseRow(e, file, c);
            }
        } else {
            parseRow(el, file, c);
        }
    }

    private static void parseRow(JsonElement el, ResourceLocation file, Collected c) {
        if (!el.isJsonObject()) {
            c.warn(file, "a row is not an object, skipped");
            return;
        }
        JsonObject o = el.getAsJsonObject();
        int keys = (o.has("item") ? 1 : 0) + (o.has("effect") ? 1 : 0) + (o.has("id") ? 1 : 0);
        if (keys != 1) {
            c.warn(file, "a row needs exactly one of item, effect, id (has " + keys + "), skipped");
            return;
        }
        String kind = o.has("item") ? "item" : o.has("effect") ? "effect" : "id";
        ResourceLocation key;
        try {
            key = ResourceLocation.tryParse(o.get(kind).getAsString());
        } catch (RuntimeException e) {
            key = null;
        }
        if (key == null) {
            c.warn(file, kind + " is not a resource location, skipped");
            return;
        }
        String name = kind + " " + key;
        if (!o.has("verbs") || !o.get("verbs").isJsonArray()) {
            c.warn(file, name + ": no verbs list, skipped");
            return;
        }
        List<RestoreVerb> verbs = new ArrayList<>();
        for (JsonElement v : o.getAsJsonArray("verbs")) {
            String problem = parseVerb(v, verbs);
            if (problem != null) {
                c.warn(file, name + ": " + problem + ", skipped");
                return;
            }
        }
        Row row = new Row(name, List.copyOf(verbs));
        switch (kind) {
            case "item" -> {
                if (!BuiltInRegistries.ITEM.containsKey(key)) {
                    c.warn(file, name + ": no such item (mod absent?), skipped");
                    return;
                }
                c.items.put(BuiltInRegistries.ITEM.get(key), row);
            }
            case "effect" -> {
                if (!BuiltInRegistries.MOB_EFFECT.containsKey(key)) {
                    c.warn(file, name + ": no such effect (mod absent?), skipped");
                    return;
                }
                c.effects.put(BuiltInRegistries.MOB_EFFECT.get(key), row);
            }
            default -> c.ids.put(key, row);
        }
        c.rows++;
    }

    /** Adds one verb to {@code into}; returns the problem, or null. */
    private static String parseVerb(JsonElement el, List<RestoreVerb> into) {
        if (!el.isJsonObject() || !el.getAsJsonObject().has("verb")) {
            return "a verb without a name";
        }
        JsonObject o = el.getAsJsonObject();
        String verb = o.get("verb").getAsString();
        try {
            switch (verb) {
                case "timed" -> {
                    net.minecraft.resources.ResourceLocation stat = dev.movingcastle.castlelib.physiology.modifier.BodyStats
                            .parseId(o.get("stat").getAsString());
                    double m = o.get("multiplier").getAsDouble();
                    long ticks = o.get("ticks").getAsLong();
                    if (stat == null) {
                        return "timed: unknown stat " + o.get("stat").getAsString();
                    }
                    if (!(m > 0) || ticks <= 0) {
                        return "timed: multiplier and ticks must be positive";
                    }
                    into.add(new RestoreVerb.Timed(stat, m, ticks));
                }
                case "refill" -> {
                    String what = o.get("what").getAsString();
                    RestoreVerb.Pool pool = switch (what) {
                        case "reserve" -> RestoreVerb.Pool.RESERVE;
                        case "glycogen" -> RestoreVerb.Pool.GLYCOGEN;
                        default -> null;
                    };
                    if (pool == null) {
                        return "refill: what must be reserve or glycogen, not " + what;
                    }
                    into.add(new RestoreVerb.Refill(pool, nonNegative(o, "amount")));
                }
                case "crash" -> {
                    if (o.has("end") && o.get("end").getAsBoolean()) {
                        into.add(new RestoreVerb.Crash(0.0, true));
                    } else {
                        double s = o.get("scale").getAsDouble();
                        if (s < 0 || s > 1) {
                            return "crash: scale must be in 0..1";
                        }
                        into.add(new RestoreVerb.Crash(s, false));
                    }
                }
                case "clear_tremor" -> into.add(new RestoreVerb.ClearTremor());
                case "borrow" -> {
                    long ticks = o.get("ticks").getAsLong();
                    double k = nonNegative(o, "return_scale");
                    if (ticks <= 0) {
                        return "borrow: ticks must be positive";
                    }
                    into.add(new RestoreVerb.Borrow(ticks, k));
                }
                case "lees_load" -> into.add(new RestoreVerb.LeesLoad(nonNegative(o, "amount")));
                case "fatigue" -> into.add(new RestoreVerb.Fatigue(nonNegative(o, "amount")));
                case "soothe_infection" -> {
                    double days = nonNegative(o, "days");
                    if (!(days > 0)) {
                        return "soothe_infection: days must be positive";
                    }
                    into.add(new RestoreVerb.SootheInfection(days));
                }
                default -> {
                    return "unknown verb " + verb;
                }
            }
        } catch (RuntimeException e) {
            return verb + ": missing or bad value (" + e.getMessage() + ")";
        }
        return null;
    }

    private static double nonNegative(JsonObject o, String field) {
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
            Collected c = new Collected();
            var ops = makeConditionalOps();
            map.keySet().stream().sorted().forEach(file -> {
                // part 2c2: a file conditioned on an absent mod loads no rows and warns nothing
                ConditionalRows.Result r = ConditionalRows.rows(map.get(file), ops);
                if (r.problem() != null) {
                    c.warn(file, r.problem());
                } else if (r.rows() != null) {
                    parseFile(r.rows(), file, c);
                }
            });
            byItem = new IdentityHashMap<>(c.items);
            byEffect = new IdentityHashMap<>(c.effects);
            byId = Map.copyOf(c.ids);
            report = new Report(c.rows, List.copyOf(c.warnings));
            WARNED_KINDS.clear();
            LOG.debug("restoratives: {} rows ({} items, {} effects, {} ids) from {} files, {} skipped", c.rows,
                    c.items.size(), c.effects.size(), c.ids.size(), map.size(), c.warnings.size());
        }
    }
}
