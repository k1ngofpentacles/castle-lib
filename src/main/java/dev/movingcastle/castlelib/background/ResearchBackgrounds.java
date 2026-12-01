package dev.movingcastle.castlelib.background;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * The textures whose research tab background is drawn as one clamped window. Filled from the opt-in files
 * {@code <ns>:castlelib/research_backgrounds.json} on every client resource reload, plus runtime additions. Common code:
 * a plain set, no client imports.
 */
public final class ResearchBackgrounds {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");

    /** Immutable; replaced as a whole on rebuild. */
    private static volatile Set<ResourceLocation> registered = Set.of();
    /** Runtime additions, merged into every rebuild. */
    private static final Set<ResourceLocation> RUNTIME = new CopyOnWriteArraySet<>();

    private ResearchBackgrounds() {
    }

    public static boolean isRegistered(ResourceLocation texture) {
        return registered.contains(texture);
    }

    /** Adds a texture for the rest of the session (kept across reloads). */
    public static void register(ResourceLocation texture) {
        RUNTIME.add(texture);
        Set<ResourceLocation> merged = new HashSet<>(registered);
        merged.add(texture);
        registered = Set.copyOf(merged);
    }

    /** Replaces the set with all files' textures plus the runtime additions. */
    public static void rebuild(Collection<ResourceLocation> fromFiles) {
        Set<ResourceLocation> merged = new HashSet<>(fromFiles);
        merged.addAll(RUNTIME);
        registered = Set.copyOf(merged);
    }

    public static int size() {
        return registered.size();
    }

    /**
     * Parses one file: {@code {"textures": ["ns:path", ...]}}. A bad id is skipped, a bad shape gives an empty list;
     * at most one WARN per file.
     */
    public static List<ResourceLocation> parse(JsonElement root, String sourceForLog) {
        List<ResourceLocation> out = new ArrayList<>();
        int bad = 0;
        String why = null;
        if (root == null || !root.isJsonObject()) {
            why = "not a JSON object";
        } else {
            JsonObject obj = root.getAsJsonObject();
            JsonElement list = obj.get("textures");
            if (list == null || !list.isJsonArray()) {
                why = "no \"textures\" array";
            } else {
                JsonArray arr = list.getAsJsonArray();
                for (JsonElement e : arr) {
                    ResourceLocation id = null;
                    if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
                        id = ResourceLocation.tryParse(e.getAsString());
                    }
                    if (id == null) {
                        bad++;
                    } else {
                        out.add(id);
                    }
                }
            }
        }
        if (why != null) {
            LOGGER.warn("[castlelib] research backgrounds: {} skipped ({})", sourceForLog, why);
        } else if (bad > 0) {
            LOGGER.warn("[castlelib] research backgrounds: {} had {} bad texture id(s), skipped", sourceForLog, bad);
        }
        return out;
    }
}
