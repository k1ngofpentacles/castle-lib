package dev.movingcastle.castlelib.construct;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A creature in a research construct cell: {@code entity:<namespace>:<path>[|key=value]...} with keys {@code scale}
 * (float, default 1), {@code yaw} (degrees, default 0) and {@code nbt} (SNBT compound, must be the last key because SNBT may
 * hold {@code |}). Common code, no client classes: the dedicated-server tests parse with it.
 *
 * <p>An unknown key, a bad id, a bad number or bad SNBT gives {@link Optional#empty()}; one WARN per distinct spec string
 * (results are cached per string, failures too, so nothing is logged or re-parsed per frame).
 */
public record EntityCellSpec(ResourceLocation id, float scale, float yaw, @Nullable CompoundTag nbt) {
    public static final String PREFIX = "entity:";
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<String, Optional<EntityCellSpec>> CACHE = new ConcurrentHashMap<>();

    public static boolean isEntityCell(String cell) {
        return cell.startsWith(PREFIX);
    }

    /** Parses a cell string; empty for anything that is not a valid entity cell (a non-entity cell is not logged). */
    public static Optional<EntityCellSpec> parse(String cell) {
        if (!isEntityCell(cell)) return Optional.empty();
        return CACHE.computeIfAbsent(cell, EntityCellSpec::parseUncached);
    }

    private static Optional<EntityCellSpec> parseUncached(String cell) {
        try {
            String rest = cell.substring(PREFIX.length());
            int bar = rest.indexOf('|');
            String idText = bar < 0 ? rest : rest.substring(0, bar);
            ResourceLocation id = idText.indexOf(':') < 0 ? null : ResourceLocation.tryParse(idText);
            if (id == null) return bad(cell, "bad entity id '" + idText + "'");
            float scale = 1.0F;
            float yaw = 0.0F;
            CompoundTag nbt = null;
            while (bar >= 0) {
                rest = rest.substring(bar + 1);
                int eq = rest.indexOf('=');
                if (eq < 0) return bad(cell, "setting without '=': " + rest);
                String key = rest.substring(0, eq);
                if (key.equals("nbt")) {
                    nbt = TagParser.parseTag(rest.substring(eq + 1));
                    break;
                }
                bar = rest.indexOf('|');
                String value = bar < 0 ? rest.substring(eq + 1) : rest.substring(eq + 1, bar);
                switch (key) {
                    case "scale" -> scale = finite(key, value);
                    case "yaw" -> yaw = finite(key, value);
                    default -> {
                        return bad(cell, "unknown setting '" + key + "'");
                    }
                }
            }
            return Optional.of(new EntityCellSpec(id, scale, yaw, nbt));
        } catch (Exception e) {
            return bad(cell, e.getMessage());
        }
    }

    private static float finite(String key, String value) {
        float f = Float.parseFloat(value.trim());
        if (!Float.isFinite(f)) throw new IllegalArgumentException("bad number for " + key + ": " + value);
        return f;
    }

    private static Optional<EntityCellSpec> bad(String cell, String why) {
        LOGGER.warn("[castlelib] construct cell '{}' draws nothing: {}", cell, why);
        return Optional.empty();
    }
}
