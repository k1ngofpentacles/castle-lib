package dev.movingcastle.castlelib.keys.client.wheel;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.keys.wheel.WheelLayoutData;
import java.io.BufferedReader;
import java.util.Optional;
import org.jetbrains.annotations.Nullable;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;
import org.slf4j.Logger;

/**
 * The dial's numbers, read once per resource reload from {@code castlelib:gui/menu_wheel_layout.json} (data, not code) and
 * parsed into {@link WheelLayoutData}. The per-count frame textures are resolved here so the draw allocates nothing.
 * Registered by {@link WheelHudEvents}.
 */
public final class WheelLayout {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation FILE = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "gui/menu_wheel_layout.json");

    private static volatile @Nullable WheelLayoutData data;
    private static volatile ResourceLocation[] frames = new ResourceLocation[0];

    private WheelLayout() {
    }

    /** The parsed layout, or null when the file is missing or broken (the dial is then not drawn; one WARN at reload). */
    static @Nullable WheelLayoutData data() {
        return data;
    }

    /** The frame texture of {@code n} menus (1..8). */
    static ResourceLocation frame(int n) {
        return frames[n];
    }

    /** The reload listener. */
    public static final class Reloader extends SimplePreparableReloadListener<Optional<JsonObject>> {
        @Override
        protected Optional<JsonObject> prepare(ResourceManager manager, ProfilerFiller profiler) {
            Optional<Resource> res = manager.getResource(FILE);
            if (res.isEmpty()) {
                LOGGER.warn("[castlelib] {} is missing: the menu wheel is not drawn", FILE);
                return Optional.empty();
            }
            try (BufferedReader r = res.get().openAsReader()) {
                return Optional.of(GsonHelper.parse(r));
            } catch (Exception e) {
                LOGGER.warn("[castlelib] {} is unreadable: the menu wheel is not drawn ({})", FILE, e.toString());
                return Optional.empty();
            }
        }

        @Override
        protected void apply(Optional<JsonObject> json, ResourceManager manager, ProfilerFiller profiler) {
            if (json.isEmpty()) {
                data = null;
                return;
            }
            try {
                WheelLayoutData d = WheelLayoutData.parse(json.get());
                ResourceLocation[] f = new ResourceLocation[9];
                for (int n = 1; n <= 8; n++) {
                    f[n] = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, d.count(n).frameFile);
                }
                frames = f;
                data = d;
            } catch (RuntimeException e) {
                data = null;
                LOGGER.warn("[castlelib] {} has a bad field: the menu wheel is not drawn ({})", FILE, e.toString());
            }
        }
    }
}
