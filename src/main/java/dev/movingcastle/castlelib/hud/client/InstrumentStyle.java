package dev.movingcastle.castlelib.hud.client;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.hud.Style;
import java.io.BufferedReader;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;
import org.slf4j.Logger;

/**
 * The HUD instruments' look, read once per resource reload (F3+T) from {@code castlelib:textures/gui/hud/hud_instruments.json}
 * (written by {@code tools/gen_hud_instruments.py}). {@code prepare} reads and parses; {@code apply} publishes one immutable
 * {@link Style} (volatile). A missing or bad file, or a missing key, falls back to the built-in default with one WARN.
 */
public final class InstrumentStyle {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation FILE =
            ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "textures/gui/hud/hud_instruments.json");

    private static volatile Style current = Style.defaults();

    private InstrumentStyle() {
    }

    /** The snapshot to draw with. */
    public static Style get() {
        return current;
    }

    /** The reload listener. */
    public static final class Reloader extends SimplePreparableReloadListener<Style> {
        @Override
        protected Style prepare(ResourceManager manager, ProfilerFiller profiler) {
            Optional<Resource> res = manager.getResource(FILE);
            if (res.isEmpty()) {
                LOGGER.warn("[castlelib] {} is missing: the HUD instruments use the built-in look", FILE);
                return Style.defaults();
            }
            try (BufferedReader r = res.get().openAsReader()) {
                JsonObject o = GsonHelper.parse(r);
                Style s = Style.parse(o);
                if (!s.warnings.isEmpty()) {
                    LOGGER.warn("[castlelib] {}: {} value(s) fell back to the built-in look, first: {}", FILE, s.warnings.size(),
                            s.warnings.get(0));
                }
                return s;
            } catch (Exception e) {
                LOGGER.warn("[castlelib] {} is unreadable: the HUD instruments use the built-in look ({})", FILE, e.toString());
                return Style.defaults();
            }
        }

        @Override
        protected void apply(Style style, ResourceManager manager, ProfilerFiller profiler) {
            current = style;
        }
    }
}
