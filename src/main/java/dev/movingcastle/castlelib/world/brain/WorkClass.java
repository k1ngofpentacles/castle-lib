package dev.movingcastle.castlelib.world.brain;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.data.CastleTable;
import dev.movingcastle.castlelib.data.CastleTables;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;

/**
 * The named work classes of the scheduler (far-fauna council, point 5). Each class has its own queue in {@link BrainClock} and
 * is bound to an allowance by the table {@code castlelib/world_brain/work_classes} (data, not code), so a later phase can move
 * a class between the everyday and the events allowance with a data file. Phase 1 uses {@link #NEAR_PULSE},
 * {@link #EVENT_UPKEEP} and {@link #EVENT_CAST}; the other five exist and stay empty.
 */
public enum WorkClass {
    NEAR_PULSE("near_pulse"), FAR_STEP("far_step"), BUILD_BETWEEN_TICKS("build_between_ticks"), COMMIT("commit"),
    TURN_OUT("turn_out"), STREAM_FLUSH("stream_flush"), EVENT_UPKEEP("event_upkeep"), EVENT_CAST("event_cast");

    public static final Codec<WorkClass> CODEC = Codec.STRING.comapFlatMap(s -> {
        for (WorkClass c : values()) {
            if (c.id.equals(s)) {
                return DataResult.success(c);
            }
        }
        return DataResult.error(() -> "unknown work class " + s);
    }, c -> c.id);

    private final String id;

    WorkClass(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    // ---- the table binding ----

    /** One {@code world_brain/work_classes} entry: which allowance a class draws on. */
    public record Entry(int format, WorkClass workClass, BrainClock.Allowance allowance) {
        public static final Codec<BrainClock.Allowance> ALLOWANCE_CODEC = Codec.STRING.comapFlatMap(s -> switch (s.toLowerCase(Locale.ROOT)) {
            case "everyday" -> DataResult.success(BrainClock.Allowance.EVERYDAY);
            case "events" -> DataResult.success(BrainClock.Allowance.EVENTS);
            default -> DataResult.error(() -> "unknown allowance " + s + " (everyday or events)");
        }, a -> a.name().toLowerCase(Locale.ROOT));

        public static final Codec<Entry> CODEC = com.mojang.serialization.codecs.RecordCodecBuilder.create(i -> i.group(
                Codec.INT.optionalFieldOf("format", WorldBrainTables.KNOWN_FORMAT).forGetter(Entry::format),
                WorkClass.CODEC.fieldOf("work_class").forGetter(Entry::workClass),
                ALLOWANCE_CODEC.fieldOf("allowance").forGetter(Entry::allowance)
        ).apply(i, Entry::new));
    }

    private static CastleTable<Entry> table;
    private static volatile BrainClock.Allowance[] bound = defaults();

    /** The fallback while no table has loaded (a class with no entry): everyday, except the two event classes. */
    private static BrainClock.Allowance[] defaults() {
        BrainClock.Allowance[] out = new BrainClock.Allowance[values().length];
        for (WorkClass c : values()) {
            out[c.ordinal()] = c == EVENT_UPKEEP || c == EVENT_CAST ? BrainClock.Allowance.EVENTS : BrainClock.Allowance.EVERYDAY;
        }
        return out;
    }

    static void init() {
        table = CastleTables.register(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "world_brain_work_classes"),
                "castlelib/world_brain/work_classes", Entry.CODEC);
        table.onLoad(WorkClass::rebuild);
    }

    private static void rebuild() {
        BrainClock.Allowance[] out = defaults();
        // all() is in file id order: the last entry for a class wins, deterministically
        for (Map.Entry<ResourceLocation, Entry> e : table.all().entrySet()) {
            out[e.getValue().workClass().ordinal()] = e.getValue().allowance();
        }
        bound = out;
    }

    /** The allowance this class draws on, from the table. */
    public BrainClock.Allowance allowance() {
        return bound[ordinal()];
    }

    /** The bindings as a map (commands, tests). */
    public static Map<WorkClass, BrainClock.Allowance> bindings() {
        Map<WorkClass, BrainClock.Allowance> out = new EnumMap<>(WorkClass.class);
        for (WorkClass c : values()) {
            out.put(c, c.allowance());
        }
        return out;
    }
}
