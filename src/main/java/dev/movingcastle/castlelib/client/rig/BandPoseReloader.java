package dev.movingcastle.castlelib.client.rig;

import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.rig.BandPose;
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
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Rig P4c: reads {@code castlelib:pose_bands/<name>.json} (top-most pack's copy) on every client resource reload (F3+T).
 * A file that fails to parse keeps the previous table whole (one WARN); a missing file means "no offset" for that name.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class BandPoseReloader extends SimplePreparableReloadListener<BandPose.Table> {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");

    @SubscribeEvent
    public static void onRegister(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new BandPoseReloader());
    }

    @Override
    protected BandPose.Table prepare(ResourceManager manager, ProfilerFiller profiler) {
        Map<String, BandPose.Offsets> files = new HashMap<>();
        for (String name : BandPose.NAMES) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "pose_bands/" + name + ".json");
            Optional<Resource> res = manager.getResource(id);
            if (res.isEmpty()) continue;
            String source = id + " (" + res.get().sourcePackId() + ")";
            try (Reader r = res.get().openAsReader()) {
                files.put(name, BandPose.parseFile(JsonParser.parseReader(r), source));
            } catch (Exception e) {
                LOGGER.warn("[castlelib] pose bands: {} skipped ({}); keeping the previous table", source, e.toString());
                return null;
            }
        }
        return BandPose.table(files);
    }

    @Override
    protected void apply(BandPose.Table t, ResourceManager manager, ProfilerFiller profiler) {
        if (t == null) return;
        BandPoseModifier.publish(t);
        java.util.List<String> bad = t.violations(RigJointsReloader.current());
        if (!bad.isEmpty()) {
            LOGGER.warn("[castlelib] pose bands: {} value(s) beyond the joint table (clamped at draw), first: {}", bad.size(), bad.get(0));
        }
        LOGGER.info("[castlelib] pose bands: loaded");
    }
}
