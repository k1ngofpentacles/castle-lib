package dev.movingcastle.castlelib.physiology.modifier;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import dev.movingcastle.castlelib.CastleLib;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DataPackRegistryEvent;

/**
 * The {@code castlelib:body_stat} datapack registry (server only, not synced) and its index table: every stat gets one
 * index into the per-player value array, resolved once per server (datapack registries are fixed for a server's life).
 * The built-in ids are written by {@code tools/gen_body_stats.py}.
 */
public final class BodyStats {
    public static final ResourceKey<Registry<BodyStat>> KEY =
            ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "body_stat"));

    // gains
    public static final ResourceLocation RESERVE_REFILL = id("reserve_refill");
    public static final ResourceLocation RESERVE_CAP = id("reserve_cap");
    /** Direction down: a gain makes the crash shorter. */
    public static final ResourceLocation CRASH_LENGTH = id("crash_length");
    public static final ResourceLocation STRAIN_CLEARING = id("strain_clearing");
    public static final ResourceLocation MASK_CEILING = id("mask_ceiling");
    public static final ResourceLocation DODGE_IFRAMES = id("dodge_iframes");
    public static final ResourceLocation BLOCK_WINDOW = id("block_window");
    public static final ResourceLocation POISE = id("poise");
    /** Part 2d's Relaxing Tobacco clock (the timed verb on adrenaline fall), kept as a stat so its row still reads. */
    public static final ResourceLocation ADRENALINE_FALL = id("adrenaline_fall");
    // costs
    public static final ResourceLocation STRAIN_PER_ACTION = id("strain_per_action");
    /** Direction down: a cost makes the peak smaller. */
    public static final ResourceLocation ADRENALINE_PEAK = id("adrenaline_peak");
    public static final ResourceLocation GLYCOGEN_BURN = id("glycogen_burn");
    /** Sum stat (points of fatigue, 0..1): sleep clears fatigue only down to it. */
    public static final ResourceLocation FATIGUE_FLOOR = id("fatigue_floor");

    private static volatile Table table;

    private BodyStats() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, path);
    }

    /** A stat id from JSON: a bare path means {@code castlelib:<path>}; null when malformed. */
    public static ResourceLocation parseId(String s) {
        return s.indexOf(':') < 0 ? ResourceLocation.tryBuild(CastleLib.MODID, s) : ResourceLocation.tryParse(s);
    }

    public static void init(IEventBus modBus) {
        modBus.addListener(BodyStats::onNewDataRegistry);
    }

    private static void onNewDataRegistry(DataPackRegistryEvent.NewRegistry event) {
        event.dataPackRegistry(KEY, BodyStat.CODEC);
    }

    /** The table of {@code server} (built at the first call per server; a field compare after that). */
    public static Table table(MinecraftServer server) {
        Table t = table;
        if (t != null && t.server == server) {
            return t;
        }
        return build(server);
    }

    /** The last table built (null before any server). */
    public static Table current() {
        return table;
    }

    /** Drops the table (server stopped). */
    public static void clear() {
        table = null;
    }

    private static synchronized Table build(MinecraftServer server) {
        Table t = table;
        if (t != null && t.server == server) {
            return t;
        }
        List<Map.Entry<ResourceKey<BodyStat>, BodyStat>> entries = new ArrayList<>();
        server.registryAccess().registry(KEY).ifPresent(r -> entries.addAll(r.entrySet()));
        entries.sort(Comparator.comparing(e -> e.getKey().location()));
        ResourceLocation[] ids = new ResourceLocation[entries.size()];
        BodyStat[] stats = new BodyStat[entries.size()];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = entries.get(i).getKey().location();
            stats[i] = entries.get(i).getValue();
        }
        t = new Table(server, ids, stats);
        table = t;
        com.mojang.logging.LogUtils.getLogger().debug("castlelib body stats: {} entries", ids.length);
        return t;
    }

    /** One server's stats by index. Immutable. */
    public static final class Table {
        final MinecraftServer server;
        private final ResourceLocation[] ids;
        private final BodyStat[] stats;
        private final Object2IntOpenHashMap<ResourceLocation> index = new Object2IntOpenHashMap<>();

        Table(MinecraftServer server, ResourceLocation[] ids, BodyStat[] stats) {
            this.server = server;
            this.ids = ids;
            this.stats = stats;
            index.defaultReturnValue(-1);
            for (int i = 0; i < ids.length; i++) {
                index.put(ids[i], i);
            }
        }

        /** The index of {@code id}, -1 when no such stat. No allocation. */
        public int index(ResourceLocation id) {
            return index.getInt(id);
        }

        public int size() {
            return ids.length;
        }

        public BodyStat stat(int i) {
            return stats[i];
        }

        public ResourceLocation id(int i) {
            return ids[i];
        }
    }
}
