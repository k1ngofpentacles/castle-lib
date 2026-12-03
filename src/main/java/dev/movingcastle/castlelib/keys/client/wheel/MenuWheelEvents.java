package dev.movingcastle.castlelib.keys.client.wheel;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.keys.client.CastleKeys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import org.lwjgl.glfw.GLFW;

/**
 * Wires the menu key to {@link MenuWheel}. Hooks, all verified in the NeoForge 21.1.265 sources:
 * <ul>
 * <li>edges: {@code InputEvent.Key} and {@code InputEvent.MouseButton.Pre} (key edges with the event's own timing, so a
 * tap is not rounded to a 50 ms tick);</li>
 * <li>camera: {@code CalculatePlayerTurnEvent} fires inside {@code MouseHandler.turnPlayer} once per frame; the mouse
 * movement of the frame is read from {@code MouseHandler.getXVelocity/getYVelocity} (the accumulators) and the
 * sensitivity is set so {@code s * 0.6 + 0.2} is zero, which turns the camera by nothing;</li>
 * <li>mouse buttons while open: {@code MouseButton.Pre} is cancelled for left and right (press, and the matching release).</li>
 * </ul>
 * Every handler returns at once while the wheel is idle.
 */
public final class MenuWheelEvents {
    /** Sensitivity that makes vanilla's {@code s * 0.6F + 0.2F} come out as zero (so the turn is 0). */
    private static final double NO_TURN_SENSITIVITY = -(double) 0.2F / (double) 0.6F;
    private static boolean consumedLeft;
    private static boolean consumedRight;

    private MenuWheelEvents() {
    }

    @EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModBus {
        private ModBus() {
        }

        @SubscribeEvent
        public static void onKeys(RegisterKeyMappingsEvent event) {
            CastleKeys.register(event, MenuWheel.MENU_KEY, MenuWheel.ANY_MENU);
            DebugMenus.register(event);
            DebugWheel.register(event);
        }
    }

    @EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
    public static final class GameBus {
        private GameBus() {
        }

        @SubscribeEvent
        public static void onKey(InputEvent.Key event) {
            int action = event.getAction();
            if (action == GLFW.GLFW_REPEAT || !MenuWheel.MENU_KEY.matches(event.getKey(), event.getScanCode())) {
                return;
            }
            edge(action == GLFW.GLFW_PRESS);
        }

        @SubscribeEvent
        public static void onMouse(InputEvent.MouseButton.Pre event) {
            int button = event.getButton();
            boolean press = event.getAction() == GLFW.GLFW_PRESS;
            if (MenuWheel.MENU_KEY.matchesMouse(button)) {
                edge(press);
                return;
            }
            if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT && button != GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                return;
            }
            boolean left = button == GLFW.GLFW_MOUSE_BUTTON_LEFT;
            if (!press) {
                // release: cancel only if we cancelled its press, or the attack/use key would stay held
                if (left ? consumedLeft : consumedRight) {
                    if (left) consumedLeft = false; else consumedRight = false;
                    event.setCanceled(true);
                }
                return;
            }
            if (MenuWheel.isIdle() || !MenuWheel.visibleForInput() || Minecraft.getInstance().screen != null) {
                // a press we let through: a stale mark (release lost to focus change) must not eat its release
                if (left) consumedLeft = false; else consumedRight = false;
                return;
            }
            event.setCanceled(true);
            if (left) {
                consumedLeft = true;
                if (MenuWheel.isLatched()) MenuWheel.leftClick();
            } else {
                consumedRight = true;
                if (MenuWheel.isLatched()) MenuWheel.rightClick();
            }
        }

        private static void edge(boolean press) {
            if (Minecraft.getInstance().screen != null) {
                return;
            }
            if (press) {
                if (MenuWheel.MENU_KEY.getKeyConflictContext().isActive()) {
                    MenuWheel.keyDown();
                }
            } else if (!MenuWheel.isIdle()) {
                MenuWheel.keyUp();
            }
        }

        @SubscribeEvent
        public static void onTurn(CalculatePlayerTurnEvent event) {
            if (!MenuWheel.capturesMouse()) {
                return;
            }
            MouseHandler mh = Minecraft.getInstance().mouseHandler;
            MenuWheel.move(mh.getXVelocity(), mh.getYVelocity());
            event.setMouseSensitivity(NO_TURN_SENSITIVITY);
            event.setCinematicCameraEnabled(false);
        }

        @SubscribeEvent
        public static void onTick(ClientTickEvent.Post event) {
            if (MenuWheel.isIdle()) {
                return;
            }
            MenuWheel.tick();
        }
    }
}
