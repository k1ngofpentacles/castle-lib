package dev.movingcastle.castlelib.keys.client.wheel;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import dev.movingcastle.castlelib.keys.KeyRule;
import dev.movingcastle.castlelib.keys.client.CastleKeys;
import dev.movingcastle.castlelib.keys.client.ControlsFilter;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

/**
 * Harness debug, JVM properties only; nothing registers and no listener exists unless one is set.
 * <ul>
 * <li>{@code castlelib.debug.wheel=<dirDeg>|none|cycle}: once the player is in a world, hold the wheel open as
 * {@code /castlelib wheel open} does ({@code cycle} sweeps the direction from -90 to 90 over 4 s, repeating);</li>
 * <li>{@code castlelib.debug.controls=hidden|showall}: about 2 s after joining, open the Controls screen
 * ({@code showall} sets the K3 state first);</li>
 * <li>with {@code castlelib.debug.menus} also set: two sample keys sharing default K, one gated always off.</li>
 * </ul>
 */
final class DebugWheel {
    private static final String WHEEL = "castlelib.debug.wheel";
    private static final String CONTROLS = "castlelib.debug.controls";
    private static final int DELAY_TICKS = 40;
    private static final int CYCLE_TICKS = 80;

    private static double fixedDir = Double.NaN;
    private static boolean cycle;
    private static boolean wheelOn;
    private static String controls;
    private static int joined;
    private static boolean controlsDone;

    private DebugWheel() {
    }

    static void register(RegisterKeyMappingsEvent event) {
        if (System.getProperty(DebugMenus.PROPERTY) != null) {
            KeyMapping visible = new KeyMapping("key.castlelib.debug_clash_visible", KeyConflictContext.IN_GAME,
                    InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, "key.categories.castlelib");
            KeyMapping gated = new KeyMapping("key.castlelib.debug_clash_gated", KeyConflictContext.IN_GAME,
                    InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, "key.categories.castlelib");
            CastleKeys.register(event, visible, KeyRule.always());
            CastleKeys.register(event, gated, KeyRule.not(KeyRule.always()));
        }
        String w = System.getProperty(WHEEL);
        controls = System.getProperty(CONTROLS);
        if (w != null) {
            w = w.trim();
            wheelOn = true;
            if (w.equalsIgnoreCase("cycle")) {
                cycle = true;
            } else if (!w.equalsIgnoreCase("none")) {
                try {
                    fixedDir = Math.max(-90, Math.min(90, Double.parseDouble(w)));
                } catch (NumberFormatException e) {
                    wheelOn = false;
                }
            }
        }
        if (wheelOn || controls != null) {
            NeoForge.EVENT_BUS.addListener(DebugWheel::onTick);
        }
    }

    private static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            joined = 0;
            controlsDone = false;
            return;
        }
        joined++;
        if (controls != null && !controlsDone && joined >= DELAY_TICKS) {
            controlsDone = true;
            ControlsFilter.debugShowAll("showall".equalsIgnoreCase(controls.trim()));
            mc.setScreen(new KeyBindsScreen(null, mc.options));
            LogUtils.getLogger().info("[castlelib] debug controls screen opened ({})", controls);
            return;
        }
        if (!wheelOn || mc.screen != null || joined < 10) {
            return;
        }
        if (MenuWheel.isIdle()) {
            if (MenuWheel.debugOpen(fixedDir)) {
                LogUtils.getLogger().info("[castlelib] debug wheel opened ({})", System.getProperty(WHEEL));
            }
            return;
        }
        if (cycle) {
            double phase = ((joined - 10) % CYCLE_TICKS) / (double) CYCLE_TICKS;
            MenuWheel.debugDir(-90 + 180 * phase);
        }
    }
}
