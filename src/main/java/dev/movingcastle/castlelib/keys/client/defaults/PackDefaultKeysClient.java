package dev.movingcastle.castlelib.keys.client.defaults;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.keys.defaults.PackDefaultKeys;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.slf4j.Logger;

/**
 * lq-212: reads {@code config/castlelib-default-keys.json} once and replaces the default key of every named
 * {@link KeyMapping}. Saved bindings are never touched; mappings with no saved line also get the new default as current key.
 *
 * <p>Hook: the first {@link ScreenEvent.Init.Pre} of any screen. Minecraft runs the initial screens only after the mod
 * load reload finished, and {@code ClientModLoader.finishModLoading} queues {@code options.load(true)} (the saved key
 * lines for every mod mapping) before that, so every mapping exists and saved keys are already applied.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class PackDefaultKeysClient {
    private static final Logger LOGGER = LogUtils.getLogger();
    static final String FILE_NAME = "castlelib-default-keys.json";

    private static boolean applied;
    private static Field defaultKeyField;
    private static Field defaultModifierField;

    private PackDefaultKeysClient() {
    }

    @SubscribeEvent
    public static void onFirstScreen(ScreenEvent.Init.Pre event) {
        if (applied) {
            return;
        }
        applied = true;
        try {
            apply(Minecraft.getInstance());
        } catch (Throwable t) {
            LOGGER.warn("[castlelib] pack default keys: failed, nothing changed further", t);
        }
    }

    private static void apply(Minecraft mc) throws IOException {
        Path file = FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
        if (!Files.isRegularFile(file)) {
            LOGGER.warn("[castlelib] pack default keys: {} not found, defaults unchanged", file);
            return;
        }
        List<String> problems = new ArrayList<>();
        Map<String, String> defaults = PackDefaultKeys.parse(Files.readString(file, StandardCharsets.UTF_8), problems);
        for (String p : problems) {
            LOGGER.warn("[castlelib] pack default keys: {}: {}", FILE_NAME, p);
        }
        if (defaults.isEmpty()) {
            if (problems.isEmpty()) {
                LOGGER.warn("[castlelib] pack default keys: {} has no entries, defaults unchanged", FILE_NAME);
            }
            return;
        }
        Map<String, KeyMapping> byName = new HashMap<>();
        for (KeyMapping m : mc.options.keyMappings) {
            byName.put(m.getName(), m);
        }
        PackDefaultKeys.Plan plan = PackDefaultKeys.plan(defaults, byName.keySet(), savedNames(mc.gameDirectory.toPath()));
        Field keyField;
        Field modField;
        try {
            keyField = defaultKeyField();
            modField = defaultModifierField();
        } catch (ReflectiveOperationException e) {
            LOGGER.warn("[castlelib] pack default keys: cannot reach KeyMapping default fields, defaults unchanged", e);
            return;
        }
        int changed = 0;
        for (PackDefaultKeys.Step s : plan.steps()) {
            if (s.action() == PackDefaultKeys.Action.SKIP_UNKNOWN) {
                LOGGER.warn("[castlelib] pack default keys: no key mapping named {}, skipped", s.mapping());
                continue;
            }
            InputConstants.Key key;
            try {
                key = InputConstants.getKey(s.keyName());
            } catch (RuntimeException e) {
                LOGGER.warn("[castlelib] pack default keys: unknown key name {} for {}, skipped", s.keyName(), s.mapping());
                continue;
            }
            KeyMapping m = byName.get(s.mapping());
            try {
                keyField.set(m, key);
                modField.set(m, KeyModifier.NONE);
            } catch (IllegalAccessException e) {
                LOGGER.warn("[castlelib] pack default keys: cannot set default of {}", s.mapping(), e);
                continue;
            }
            if (s.action() == PackDefaultKeys.Action.SET_DEFAULT_AND_CURRENT) {
                m.setKeyModifierAndCode(KeyModifier.NONE, key);
            }
            changed++;
        }
        KeyMapping.resetMapping();
        LOGGER.info("[castlelib] pack default keys: {} of {} entries applied", changed, plan.steps().size());
    }

    /** Names of mappings with a {@code key_<name>:} line in options.txt. */
    private static Set<String> savedNames(Path gameDir) throws IOException {
        Set<String> out = new HashSet<>();
        Path options = gameDir.resolve("options.txt");
        if (!Files.isRegularFile(options)) {
            return out;
        }
        for (String line : Files.readAllLines(options, StandardCharsets.UTF_8)) {
            if (line.startsWith("key_")) {
                int colon = line.indexOf(':');
                if (colon > 4) {
                    out.add(line.substring(4, colon));
                }
            }
        }
        return out;
    }

    private static Field defaultKeyField() throws ReflectiveOperationException {
        if (defaultKeyField == null) {
            Field f = KeyMapping.class.getDeclaredField("defaultKey");
            f.setAccessible(true);
            defaultKeyField = f;
        }
        return defaultKeyField;
    }

    private static Field defaultModifierField() throws ReflectiveOperationException {
        if (defaultModifierField == null) {
            Field f = KeyMapping.class.getDeclaredField("keyModifierDefault");
            f.setAccessible(true);
            defaultModifierField = f;
        }
        return defaultModifierField;
    }
}
