package dev.movingcastle.castlelib.client;

import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.background.ResearchBackgrounds;
import dev.movingcastle.castlelib.mixin.CastleLibMixinPlugin;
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
import java.util.List;

/**
 * Reads {@code <ns>:castlelib/research_backgrounds.json} from every namespace and every pack on each client resource
 * reload (files read in {@code prepare}, off the render thread; the set published in {@code apply}).
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class ResearchBackgroundReloader extends SimplePreparableReloadListener<List<ResourceLocation>> {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static final String PATH = "castlelib/research_backgrounds.json";

    @SubscribeEvent
    public static void onRegister(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new ResearchBackgroundReloader());
    }

    @Override
    protected List<ResourceLocation> prepare(ResourceManager manager, ProfilerFiller profiler) {
        List<ResourceLocation> all = new ArrayList<>();
        for (String ns : manager.getNamespaces()) {
            ResourceLocation file = ResourceLocation.fromNamespaceAndPath(ns, PATH);
            for (Resource res : manager.getResourceStack(file)) {
                String source = ns + ":" + PATH + " (" + res.sourcePackId() + ")";
                try (Reader reader = res.openAsReader()) {
                    all.addAll(ResearchBackgrounds.parse(JsonParser.parseReader(reader), source));
                } catch (Exception e) {
                    LOGGER.warn("[castlelib] research backgrounds: {} skipped ({})", source, e.toString());
                }
            }
        }
        return all;
    }

    @Override
    protected void apply(List<ResourceLocation> files, ResourceManager manager, ProfilerFiller profiler) {
        ResearchBackgrounds.rebuild(files);
        LOGGER.info("[castlelib] research backgrounds: {} registered texture(s)", ResearchBackgrounds.size());
        if (ResearchBackgrounds.size() > 0 && !CastleLibMixinPlugin.backgroundHookApplied()) {
            LOGGER.warn("[castlelib] research backgrounds registered but the hook is missing; tabs fall back to host tiling");
        }
    }
}
