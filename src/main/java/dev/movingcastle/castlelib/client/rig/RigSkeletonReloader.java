package dev.movingcastle.castlelib.client.rig;

import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.rig.RigSkeleton;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Reader;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Bone chain part 2 (lq-73): reads every {@code assets/<ns>/rig/skeletons/**.json} on each client resource reload and
 * publishes an immutable map {@code <ns>:<path without .json>} to {@link RigSkeleton}. A file whose {@code version} is
 * not 1 is refused with one WARN.
 *
 * <p>Order against the model bake: the layers bake in the entity renderer reload's apply step, which can run before this
 * listener's apply (NeoForge adds mod listeners after vanilla's). All {@code prepare} steps finish before any {@code apply}
 * starts, so the map is published at the end of {@code prepare}; a bake in the same reload then sees the new files.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class RigSkeletonReloader extends SimplePreparableReloadListener<Map<ResourceLocation, RigSkeleton>> {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static final FileToIdConverter FILES = FileToIdConverter.json("rig/skeletons");
    private static volatile Map<ResourceLocation, RigSkeleton> current = Map.of();

    @SubscribeEvent
    public static void onRegister(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new RigSkeletonReloader());
    }

    /** The loaded skeleton, or null when not (yet) loaded or refused. */
    public static RigSkeleton get(ResourceLocation id) {
        return current.get(id);
    }

    /** The published map (immutable, never null). */
    public static Map<ResourceLocation, RigSkeleton> current() {
        return current;
    }

    @Override
    protected Map<ResourceLocation, RigSkeleton> prepare(ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, RigSkeleton> out = new HashMap<>();
        for (Map.Entry<ResourceLocation, Resource> e : FILES.listMatchingResources(manager).entrySet()) {
            ResourceLocation id = FILES.fileToId(e.getKey());
            String source = e.getKey() + " (" + e.getValue().sourcePackId() + ")";
            try (Reader reader = e.getValue().openAsReader()) {
                var json = JsonParser.parseReader(reader);
                int version = json.isJsonObject() && json.getAsJsonObject().has("version")
                        && json.getAsJsonObject().get("version").isJsonPrimitive()
                        ? json.getAsJsonObject().get("version").getAsInt() : -1;
                if (version != 1) {
                    LOGGER.warn("[castlelib] rig skeleton: {} has version {}, only 1 is read; refused", source, version);
                    continue;
                }
                RigSkeleton s = RigSkeleton.parse(json, source);
                if (!s.refused()) out.put(id, s);
            } catch (Exception ex) {
                LOGGER.warn("[castlelib] rig skeleton: {} skipped ({})", source, ex.toString());
            }
        }
        Map<ResourceLocation, RigSkeleton> map = Collections.unmodifiableMap(out);
        current = map; // published early on purpose: see the class comment
        return map;
    }

    @Override
    protected void apply(Map<ResourceLocation, RigSkeleton> map, ResourceManager manager, ProfilerFiller profiler) {
        current = map;
        LOGGER.info("[castlelib] rig skeletons: {} loaded", map.size());
    }
}
