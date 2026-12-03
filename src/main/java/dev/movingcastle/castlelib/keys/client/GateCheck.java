package dev.movingcastle.castlelib.keys.client;

import com.mojang.logging.LogUtils;
import dev.movingcastle.castlelib.keys.GateLogic;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

/** Gate check (K6, runtime half): one WARN naming every key of ours that is not registered through {@link CastleKeys}. */
public final class GateCheck {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** Mod ids whose {@code key.<modid>.*} mappings must be gated. */
    public static final List<String> OUR_MODS = List.of("castlelib", "thaumicbases", "thaumicconcilium",
            "thaumichorizons", "gadomancy", "forbiddenmagic", "interstice", "aspectinterpreter", "aspect_interpreter",
            "butchery", "butchery_alexs_mobs");

    private GateCheck() {
    }

    /** Names of our ungated mappings (empty when all are gated). */
    public static List<String> ungated() {
        Map<String, Boolean> byName = new LinkedHashMap<>();
        for (KeyMapping mapping : Minecraft.getInstance().options.keyMappings) {
            byName.put(mapping.getName(), CastleKeys.isGated(mapping));
        }
        return GateLogic.ungated(byName, OUR_MODS);
    }

    public static void run() {
        List<String> names = ungated();
        if (!names.isEmpty()) {
            LOGGER.warn("[castlelib] {} key mapping(s) of our mods are not gated through CastleKeys.register: {}",
                    names.size(), String.join(", ", names));
        }
    }
}
