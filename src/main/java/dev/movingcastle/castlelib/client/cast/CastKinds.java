package dev.movingcastle.castlelib.client.cast;

import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.cast.CastKind;
import dev.movingcastle.castlelib.cast.CastMatch;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Reload listener and holder for {@code assets/*}{@code /rig/cast_kinds} and {@code assets/*}{@code /rig/casts}. */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class CastKinds extends SimplePreparableReloadListener<CastKinds.Data> {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    /** The kind a channelled wand spell gets when no casts file names it and the config switch is on. */
    public static final ResourceLocation DEFAULT_KIND = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "point");

    record Data(Map<ResourceLocation, CastKind> kinds, List<CastMatch> casts) {
    }

    private static volatile Data current = new Data(Map.of(), List.of());

    @SubscribeEvent
    public static void onRegister(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new CastKinds());
    }

    /** Kind by id, or null. */
    public static CastKind kind(ResourceLocation id) {
        return current.kinds.get(id);
    }

    /** The first casts file matching one of the candidates, or null; its kind id, bare names under castlelib. */
    public static Pick kindFor(Iterable<String> candidates) {
        for (CastMatch m : current.casts) {
            for (String c : candidates) {
                if (m.ids().contains(c)) return new Pick(kindId(m.kind()), c);
            }
        }
        return null;
    }

    /** A casts-file hit: the kind id and the id that matched. */
    public record Pick(ResourceLocation kind, String matched) {
    }

    static ResourceLocation kindId(String s) {
        return s.indexOf(':') >= 0 ? ResourceLocation.parse(s) : ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, s);
    }

    @Override
    protected Data prepare(ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, CastKind> kinds = new HashMap<>();
        FileToIdConverter kf = FileToIdConverter.json("rig/cast_kinds");
        for (Map.Entry<ResourceLocation, Resource> en : kf.listMatchingResources(manager).entrySet()) {
            try (Reader r = en.getValue().openAsReader()) {
                kinds.put(kf.fileToId(en.getKey()), CastKind.parse(JsonParser.parseReader(r)));
            } catch (Exception ex) {
                LOGGER.warn("[castlelib] cast kind {} skipped ({})", en.getKey(), ex.toString());
            }
        }
        List<CastMatch> casts = new ArrayList<>();
        FileToIdConverter cf = FileToIdConverter.json("rig/casts");
        for (Map.Entry<ResourceLocation, Resource> en : cf.listMatchingResources(manager).entrySet()) {
            try (Reader r = en.getValue().openAsReader()) {
                casts.add(CastMatch.parse(JsonParser.parseReader(r)));
            } catch (Exception ex) {
                LOGGER.warn("[castlelib] cast file {} skipped ({})", en.getKey(), ex.toString());
            }
        }
        return new Data(Map.copyOf(kinds), List.copyOf(casts));
    }

    @Override
    protected void apply(Data data, ResourceManager manager, ProfilerFiller profiler) {
        current = data;
        LOGGER.info("[castlelib] cast poses: {} kinds, {} casts files", data.kinds.size(), data.casts.size());
    }
}
