package dev.movingcastle.castlelib.keys.client.wheel;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import dev.movingcastle.castlelib.keys.KeyRule;
import dev.movingcastle.castlelib.keys.KeysConfig;
import dev.movingcastle.castlelib.keys.client.CastleKeys;
import dev.movingcastle.castlelib.keys.wheel.MenuKeyLogic;
import dev.movingcastle.castlelib.keys.wheel.WheelPick;
import dev.movingcastle.castlelib.keys.wheel.WheelPlacement;
import dev.movingcastle.castlelib.keys.wheel.WheelStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

/**
 * The menu key (design record section 4): tap = reopen the last menu, hold = the wheel of every available menu.
 * This class owns the one {@link MenuKeyLogic} and the input glue; {@link MenuWheelEvents} feeds it from the game.
 * Costs nothing while idle: the listeners test {@link #isIdle()} (one field read) and return.
 *
 * <p><b>Read-only API for the drawing (part 2) and the inventory tabs (part 3):</b> {@link #state()}, {@link #lastMenuId()},
 * {@link #open(CastleKeys.Menu)}. All client thread only.
 */
public final class MenuWheel {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** {@code key.castlelib.menu}, default M (K4). Registered through {@code CastleKeys.register} in {@link MenuWheelEvents}. */
    public static final KeyMapping MENU_KEY = new KeyMapping("key.castlelib.menu", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_M, "key.categories.castlelib");

    /** Open only while at least one menu is available (evaluated when a press reaches the gated context). */
    static final KeyRule ANY_MENU = player -> {
        for (CastleKeys.Menu m : CastleKeys.menus()) {
            if (m.rule().test(player)) {
                return true;
            }
        }
        return false;
    };

    private static final MenuKeyLogic LOGIC = new MenuKeyLogic();
    private static final State STATE = new State();
    private static List<CastleKeys.Menu> open = List.of();
    private static @Nullable ResourceLocation lastId;
    private static @Nullable CastleKeys.Menu pending;
    private static boolean warnedStyle;
    private static boolean warnedCount;

    private MenuWheel() {
    }

    /**
     * Read-only view of the wheel. One shared instance, no allocation per call; every getter reads the logic at the time
     * of the call. Phases: CLOSED, DOWN (key held, nothing to draw yet), OPENING, OPEN, CLOSING, LATCHED.
     */
    public static final class State {
        private State() {
        }

        public MenuKeyLogic.Phase phase() {
            return LOGIC.phase(now());
        }

        /** True when something should be drawn: not CLOSED and not DOWN. */
        public boolean visible() {
            MenuKeyLogic.Phase p = phase();
            return p != MenuKeyLogic.Phase.CLOSED && p != MenuKeyLogic.Phase.DOWN;
        }

        /** Opacity progress 0..1 (rises while opening, falls while closing). */
        public double t() {
            return LOGIC.t(now());
        }

        /** Motion progress {@code 1 - (1 - t)^2}. */
        public double e() {
            return LOGIC.e(now());
        }

        /** The available menus read when the key went down (empty when closed). Same order as the slots. Do not modify. */
        public List<CastleKeys.Menu> menus() {
            return open;
        }

        public int count() {
            return open.size();
        }

        /** The slot in the socket (the one the key release opens), or -1 when closed. */
        public int picked() {
            return LOGIC.slot();
        }

        /** The iris's eased turn in slots (unwrapped); item {@code i} stands {@code i - turn} slots from the socket. */
        public double turn() {
            return LOGIC.turn(now());
        }

        /** Index of the last menu among {@link #menus()}, or -1: where the pearl goes. */
        public int lastSlot() {
            return LOGIC.lastSlot();
        }

        /** Id of the last menu opened (memory only), or null. */
        public @Nullable ResourceLocation lastMenuId() {
            return lastId;
        }

        /** Configured placement. */
        public WheelPlacement placement() {
            return KeysConfig.wheelPlacement();
        }

        /** Skin to draw: the configured one if built, else astrolabe (one WARN for the others). */
        public WheelStyle style() {
            WheelStyle s = KeysConfig.wheelStyle();
            if (s != WheelStyle.ASTROLABE) {
                if (!warnedStyle) {
                    warnedStyle = true;
                    LOGGER.warn("[castlelib] menuWheel.style={} is not built yet; using astrolabe", s.name().toLowerCase());
                }
                return WheelStyle.ASTROLABE;
            }
            return s;
        }
    }

    /** The shared read-only view. */
    public static State state() {
        return STATE;
    }

    /** The last menu opened this session, or null (also when it is no longer registered). */
    public static @Nullable ResourceLocation lastMenuId() {
        return lastId;
    }

    /** Opens a menu and remembers it as the last (used by the tabs on click). */
    public static void open(CastleKeys.Menu menu) {
        lastId = menu.id();
        menu.open().run();
    }

    // ---- glue used by MenuWheelEvents ----

    static boolean isIdle() {
        return LOGIC.isIdle() && pending == null;
    }

    static boolean capturesMouse() {
        return LOGIC.capturesMouse();
    }

    static boolean visibleForInput() {
        MenuKeyLogic.Phase p = LOGIC.phase(now());
        return p == MenuKeyLogic.Phase.OPENING || p == MenuKeyLogic.Phase.OPEN || p == MenuKeyLogic.Phase.LATCHED;
    }

    static boolean isLatched() {
        return LOGIC.phase(now()) == MenuKeyLogic.Phase.LATCHED;
    }

    static void keyDown() {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null) {
            return;
        }
        if (LOGIC.phase(now()) == MenuKeyLogic.Phase.LATCHED) {
            handle(LOGIC.keyDown(now(), KeysConfig.wheelParams(), open.size(), -1));
            return;
        }
        List<CastleKeys.Menu> list = new ArrayList<>();
        for (CastleKeys.Menu m : CastleKeys.menus()) {
            if (m.rule().test(player)) {
                list.add(m);
            }
        }
        if (list.size() > WheelPick.MAX_MENUS) {
            if (!warnedCount) {
                warnedCount = true;
                LOGGER.warn("[castlelib] {} menus are available; the wheel shows the first {}", list.size(), WheelPick.MAX_MENUS);
            }
            list = new ArrayList<>(list.subList(0, WheelPick.MAX_MENUS));
        }
        int last = -1;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id().equals(lastId)) {
                last = i;
            }
        }
        open = Collections.unmodifiableList(list);
        handle(LOGIC.keyDown(now(), KeysConfig.wheelParams(), list.size(), last));
    }

    static void keyUp() {
        handle(LOGIC.keyUp(now()));
    }

    static void leftClick() {
        handle(LOGIC.confirmClick(now()));
    }

    static void rightClick() {
        handle(LOGIC.cancel(now()));
    }

    /** One scroll notch (the event's vertical delta): turns the iris while the wheel is held or latched. */
    static void scroll(double delta) {
        LOGIC.scroll(now(), delta);
    }

    /** Called from the client tick while not idle. */
    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (pending != null) {
            CastleKeys.Menu m = pending;
            pending = null;
            if (mc.player != null && mc.screen == null) {
                open(m);
            }
        }
        if (LOGIC.isIdle()) {
            return;
        }
        if (mc.player == null || (mc.screen != null && LOGIC.capturesMouse())) {
            // a screen opened (Esc, a chat key) or the player left: drop the wheel at once, no outcome
            LOGIC.reset();
            open = List.of();
            return;
        }
        LOGIC.update(now());
        if (LOGIC.isIdle()) {
            open = List.of();
        }
    }

    /** Debug: hold the wheel open at {@code dirDeg} (NaN = nothing picked). False when no menu is available. */
    static boolean debugOpen(double dirDeg) {
        Player player = Minecraft.getInstance().player;
        if (player == null) {
            return false;
        }
        List<CastleKeys.Menu> list = new ArrayList<>();
        for (CastleKeys.Menu m : CastleKeys.menus()) {
            if (m.rule().test(player) && list.size() < WheelPick.MAX_MENUS) {
                list.add(m);
            }
        }
        if (list.isEmpty()) {
            return false;
        }
        int last = -1;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id().equals(lastId)) {
                last = i;
            }
        }
        open = Collections.unmodifiableList(list);
        LOGIC.debugOpen(now(), KeysConfig.wheelParams(), list.size(), last, dirDeg);
        return true;
    }

    /** Debug (cycle): new direction on the open debug wheel, no fade restart. */
    static void debugDir(double dirDeg) {
        LOGIC.debugDir(now(), dirDeg);
    }

    static void debugClose() {
        LOGIC.debugClose(now());
    }

    private static void handle(MenuKeyLogic.Outcome o) {
        if (o.kind() == MenuKeyLogic.Kind.OPEN_MENU && o.slot() >= 0 && o.slot() < open.size()) {
            // lastId is set by open() when the menu really opens (tick drops pending if a screen came up)
            pending = open.get(o.slot());
        }
    }

    private static double now() {
        return Util.getNanos() / 1.0e9;
    }
}
