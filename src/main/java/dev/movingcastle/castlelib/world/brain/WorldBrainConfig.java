package dev.movingcastle.castlelib.world.brain;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.ModConfigSpec;

/** The world brain's SERVER config ({@code castlelib-server.toml}). Off means no listener does work. */
public final class WorldBrainConfig {
    public static final String FILE = "castlelib-server.toml";
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue ENABLED;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("worldBrain");
        ENABLED = b.comment("Castle Lib's world brain (animal ecology and wildlife events). Off: nothing is indexed and no goal is added.")
                .define("enabled", true);
        b.pop();
        b.push("groupAwareness");
        GA_ENABLED = b.comment("PROVISIONAL(ga): group awareness prototype. An explosion makes nearby zombies react in cells: one leader each, the rest follow a moment later. Off: the explosion listener returns at once.")
                .define("enabled", false);
        GA_CELL = b.comment("Cell size in blocks (a mob's cell is floor(position / cell size), computed when the blast goes off).")
                .defineInRange("cellSize", 16, 4, 64);
        GA_HEARING = b.comment("Hearing reach = explosion radius times this.")
                .defineInRange("hearingFactor", 4.0, 0.5, 32.0);
        GA_MIN = b.comment("Followers react this many ticks after the leader at the earliest (4 = 0.2 s).")
                .defineInRange("staggerMinTicks", 4, 0, 200);
        GA_MAX = b.comment("Followers react this many ticks after the leader at the latest (10 = 0.5 s).")
                .defineInRange("staggerMaxTicks", 10, 0, 200);
        GA_GROUP = b.comment("Followers per cell (the leader is extra).")
                .defineInRange("maxGroupSize", 16, 0, 256);
        GA_AWARE = b.comment("Ticks the reaction lasts before the mob's own AI takes over again (60 = 3 s).")
                .defineInRange("awarenessTicks", 60, 1, 1200);
        GA_FLEE = b.comment("Blocks from the blast that the mob steps away to.")
                .defineInRange("fleeDistance", 8.0, 1.0, 64.0);
        GA_EXCLUDED = b.comment("Entity type ids that never take part, for example minecraft:zombie.")
                .defineListAllowEmpty("excludedTypes", List.of(), () -> "minecraft:zombie", o -> o instanceof String);
        b.pop();
        SPEC = b.build();
    }

    private static final ModConfigSpec.BooleanValue GA_ENABLED;
    private static final ModConfigSpec.IntValue GA_CELL;
    private static final ModConfigSpec.DoubleValue GA_HEARING;
    private static final ModConfigSpec.IntValue GA_MIN;
    private static final ModConfigSpec.IntValue GA_MAX;
    private static final ModConfigSpec.IntValue GA_GROUP;
    private static final ModConfigSpec.IntValue GA_AWARE;
    private static final ModConfigSpec.DoubleValue GA_FLEE;
    private static final ModConfigSpec.ConfigValue<List<? extends String>> GA_EXCLUDED;

    // test overrides (null: the config decides); the tests set them through WorldBrainTestAccess
    private static Boolean oEnabled;
    private static Integer oCell;
    private static Double oHearing;
    private static Integer oMin;
    private static Integer oMax;
    private static Integer oGroup;
    private static Integer oAware;
    private static Double oFlee;
    private static Set<ResourceLocation> oExcluded;
    private static List<? extends String> excludedSource;
    private static Set<ResourceLocation> excludedCache = Set.of();

    private WorldBrainConfig() {
    }

    /** PROVISIONAL(ga): group awareness switch (default off). */
    public static boolean gaEnabled() {
        Boolean o = oEnabled;
        return o != null ? o : SPEC.isLoaded() && GA_ENABLED.get();
    }

    public static int gaCellSize() {
        Integer o = oCell;
        return o != null ? o : SPEC.isLoaded() ? GA_CELL.get() : 16;
    }

    public static double gaHearingFactor() {
        Double o = oHearing;
        return o != null ? o : SPEC.isLoaded() ? GA_HEARING.get() : 4.0;
    }

    public static int gaStaggerMin() {
        Integer o = oMin;
        return o != null ? o : SPEC.isLoaded() ? GA_MIN.get() : 4;
    }

    public static int gaStaggerMax() {
        Integer o = oMax;
        return o != null ? o : SPEC.isLoaded() ? GA_MAX.get() : 10;
    }

    public static int gaMaxGroupSize() {
        Integer o = oGroup;
        return o != null ? o : SPEC.isLoaded() ? GA_GROUP.get() : 16;
    }

    public static int gaAwarenessTicks() {
        Integer o = oAware;
        return o != null ? o : SPEC.isLoaded() ? GA_AWARE.get() : 60;
    }

    public static double gaFleeDistance() {
        Double o = oFlee;
        return o != null ? o : SPEC.isLoaded() ? GA_FLEE.get() : 8.0;
    }

    /** The excluded entity type ids; parsed once per config list, so a per-mob check allocates nothing. */
    public static Set<ResourceLocation> gaExcluded() {
        Set<ResourceLocation> o = oExcluded;
        if (o != null) {
            return o;
        }
        if (!SPEC.isLoaded()) {
            return Set.of();
        }
        List<? extends String> list = GA_EXCLUDED.get();
        if (list != excludedSource) {
            Set<ResourceLocation> parsed = new HashSet<>();
            for (String s : list) {
                ResourceLocation id = ResourceLocation.tryParse(s);
                if (id != null) {
                    parsed.add(id);
                }
            }
            excludedCache = parsed;
            excludedSource = list;
        }
        return excludedCache;
    }

    /** Test seam: overrides one group awareness value by its TOML key. */
    public static void gaSet(String key, Object value) {
        switch (key) {
            case "enabled" -> oEnabled = (Boolean) value;
            case "cellSize" -> oCell = ((Number) value).intValue();
            case "hearingFactor" -> oHearing = ((Number) value).doubleValue();
            case "staggerMinTicks" -> oMin = ((Number) value).intValue();
            case "staggerMaxTicks" -> oMax = ((Number) value).intValue();
            case "maxGroupSize" -> oGroup = ((Number) value).intValue();
            case "awarenessTicks" -> oAware = ((Number) value).intValue();
            case "fleeDistance" -> oFlee = ((Number) value).doubleValue();
            case "excludedTypes" -> {
                Set<ResourceLocation> s = new HashSet<>();
                for (Object e : (Iterable<?>) value) {
                    s.add(ResourceLocation.parse(e.toString()));
                }
                oExcluded = s;
            }
            default -> throw new IllegalArgumentException("no group awareness key " + key);
        }
    }

    /** Test seam: drops every override. */
    public static void gaReset() {
        oEnabled = null;
        oCell = null;
        oHearing = null;
        oMin = null;
        oMax = null;
        oGroup = null;
        oAware = null;
        oFlee = null;
        oExcluded = null;
    }

    /** The switch; true while the config has not loaded yet (the file loads with the server, before any level). */
    public static boolean enabled() {
        return !SPEC.isLoaded() || ENABLED.get();
    }
}
