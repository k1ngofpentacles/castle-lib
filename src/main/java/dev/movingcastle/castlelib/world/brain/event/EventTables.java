package dev.movingcastle.castlelib.world.brain.event;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.data.CastleTable;
import dev.movingcastle.castlelib.data.CastleTables;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The CastleTables table {@code castlelib/world_brain/events} and its cached, id-ordered list of instances. */
public final class EventTables {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib/worldbrain");

    /** An event instance with its file id. */
    public record Named(ResourceLocation id, EventEntry entry) {
    }

    private static CastleTable<EventEntry> table;
    private static volatile List<Named> cache = List.of();

    private EventTables() {
    }

    public static void init() {
        table = CastleTables.register(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "world_brain_events"),
                "castlelib/world_brain/events", EventEntry.CODEC);
        table.onLoad(EventTables::rebuild);
    }

    private static void rebuild() {
        List<Named> out = new ArrayList<>();
        for (Map.Entry<ResourceLocation, EventEntry> e : table.all().entrySet()) {
            if (e.getValue().format() > dev.movingcastle.castlelib.world.brain.WorldBrainTables.KNOWN_FORMAT) {
                LOG.warn("Castle Lib world brain: events file {} has format {} but this build knows format {}; reading it as format {}",
                        e.getKey(), e.getValue().format(), dev.movingcastle.castlelib.world.brain.WorldBrainTables.KNOWN_FORMAT,
                        dev.movingcastle.castlelib.world.brain.WorldBrainTables.KNOWN_FORMAT);
            }
            out.add(new Named(e.getKey(), e.getValue()));
        }
        cache = List.copyOf(out);
    }

    /** The instance with this file id, or null. */
    @Nullable
    public static Named get(ResourceLocation id) {
        for (Named n : cache) {
            if (n.id().equals(id)) {
                return n;
            }
        }
        return null;
    }

    /** The first enabled instance of a kind (file id order), or null. */
    @Nullable
    public static Named firstEnabled(ResourceLocation kind) {
        for (Named n : cache) {
            if (n.entry().enabled() && n.entry().kind().equals(kind)) {
                return n;
            }
        }
        return null;
    }

    public static List<Named> all() {
        return cache;
    }
}
