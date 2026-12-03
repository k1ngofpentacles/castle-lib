package dev.movingcastle.castlelib.keys.client.wheel;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.keys.client.CastleKeys;
import dev.movingcastle.castlelib.keys.wheel.TabLayout;
import dev.movingcastle.castlelib.keys.wheel.WheelPick;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.joml.Vector2i;
import org.lwjgl.glfw.GLFW;

/**
 * The index tabs on the survival inventory (lq-180 L2 A, round 2 MANIFEST section 4): one tab per available menu,
 * right-aligned above the panel, the tap target (the last menu) in the pearl cap, a click opens the menu.
 *
 * <p>Costs nothing unless an {@link InventoryScreen} (not the creative screen, which is another class) is open with at
 * least one available menu: every handler first compares the event's screen with the one field {@link #screen}.
 * The available menus are read once, in {@code ScreenEvent.Init.Post}, never per frame. Hooks (NeoForge 21.1.265 sources):
 * <ul>
 * <li>{@code ScreenEvent.Init.Post} ({@code Screen.java:320, 337}): refresh;</li>
 * <li>{@code ContainerScreenEvent.Render.Background} ({@code AbstractContainerScreen.java:96}): after the dim and the
 * panel, before widgets and slots; the tabs lie above the panel (y &lt; topPos) so they never cover its top line.
 * {@code ScreenEvent.BackgroundRendered} is NOT posted for container screens (they override {@code renderBackground}
 * without calling {@code Screen.renderBackground}, {@code AbstractContainerScreen.java:155-158});</li>
 * <li>{@code ScreenEvent.Render.Post}: the title tooltip, over everything;</li>
 * <li>{@code ScreenEvent.MouseButtonPressed.Pre} ({@code ClientHooks.java:584-587}, called from
 * {@code MouseHandler.java:96}): cancelling consumes the click.</li>
 * </ul>
 * {@code leftPos} is read from {@code getGuiLeft()} on every draw (the recipe book moves it without an event).
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class InventoryTabs {
    static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "textures/gui/inventory_tabs.png");

    private static @Nullable Screen screen;
    private static CastleKeys.Menu[] menus = new CastleKeys.Menu[0];
    private static List<FormattedCharSequence>[] titles = newTitles(0);
    private static int count;
    // title tooltip placement, set before the draw call, read by TITLE_POSITIONER
    private static int titleCentreX;
    private static int titleTop;

    private static final ClientTooltipPositioner TITLE_POSITIONER = (guiW, guiH, x, y, w, h) -> {
        int px = Math.max(4, Math.min(titleCentreX - w / 2, guiW - w - 4));
        return new Vector2i(px, titleTop);
    };

    private InventoryTabs() {
    }

    @SuppressWarnings("unchecked")
    private static List<FormattedCharSequence>[] newTitles(int n) {
        return (List<FormattedCharSequence>[]) new List[n];
    }

    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Post event) {
        Screen s = event.getScreen();
        if (!(s instanceof InventoryScreen)) {
            if (s == screen) {
                screen = null;
                count = 0;
            }
            return;
        }
        Player player = Minecraft.getInstance().player;
        List<CastleKeys.Menu> list = new ArrayList<>();
        if (player != null) {
            for (CastleKeys.Menu m : CastleKeys.menus()) {
                if (m.rule().test(player)) {
                    list.add(m);
                }
            }
        }
        if (list.size() > WheelPick.MAX_MENUS) {
            list = new ArrayList<>(list.subList(0, WheelPick.MAX_MENUS));
        }
        count = list.size();
        menus = list.toArray(new CastleKeys.Menu[0]);
        titles = newTitles(count);
        for (int i = 0; i < count; i++) {
            titles[i] = List.of(menus[i].title().getVisualOrderText());
        }
        screen = count == 0 ? null : s;
    }

    @SubscribeEvent
    public static void onClosing(ScreenEvent.Closing event) {
        if (event.getScreen() == screen) {
            screen = null;
            count = 0;
        }
    }

    /** True only when the strip was drawn in the current frame: a narrow window with the recipe book open skips the
     *  panel draw (InventoryScreen.java:84-86), and then the invisible strip must not take clicks. */
    private static boolean drawnThisFrame;

    @SubscribeEvent
    public static void onRenderPre(ScreenEvent.Render.Pre event) {
        if (screen != null && event.getScreen() == screen) {
            drawnThisFrame = false;
        }
    }

    @SubscribeEvent
    public static void onBackground(ContainerScreenEvent.Render.Background event) {
        if (screen == null || event.getContainerScreen() != screen) {
            return;
        }
        drawnThisFrame = true;
        InventoryScreen inv = (InventoryScreen) screen;
        GuiGraphics g = event.getGuiGraphics();
        int left = inv.getGuiLeft();
        int top = inv.getGuiTop();
        int hovered = TabLayout.hit(left, top, count, event.getMouseX(), event.getMouseY());
        ResourceLocation last = MenuWheel.lastMenuId();
        int y = TabLayout.tabY(top);
        for (int i = 0; i < count; i++) {
            boolean hov = i == hovered;
            boolean tap = last != null && last.equals(menus[i].id());
            int x = TabLayout.tabX(left, count, i);
            g.blit(TEXTURE, x, y, (float) TabLayout.u(TabLayout.state(hov, tap)), 0.0F, TabLayout.TAB, TabLayout.TAB, 88, 22);
            g.renderFakeItem(menus[i].icon(), x + TabLayout.ICON_X, y + (hov ? TabLayout.ICON_Y_HOVER : TabLayout.ICON_Y_REST));
        }
    }

    @SubscribeEvent
    public static void onRenderPost(ScreenEvent.Render.Post event) {
        if (screen == null || !drawnThisFrame || event.getScreen() != screen) {
            return;
        }
        InventoryScreen inv = (InventoryScreen) screen;
        int left = inv.getGuiLeft();
        int top = inv.getGuiTop();
        int hovered = TabLayout.hit(left, top, count, event.getMouseX(), event.getMouseY());
        if (hovered < 0) {
            return;
        }
        titleCentreX = TabLayout.tabX(left, count, hovered) + TabLayout.TAB / 2;
        titleTop = top + TabLayout.TITLE_TEXT_TOP;
        event.getGuiGraphics().renderTooltip(Minecraft.getInstance().font, titles[hovered], TITLE_POSITIONER, titleCentreX, titleTop);
    }

    @SubscribeEvent
    public static void onClick(ScreenEvent.MouseButtonPressed.Pre event) {
        if (screen == null || !drawnThisFrame || event.getScreen() != screen
                || event.getButton() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return;
        }
        InventoryScreen inv = (InventoryScreen) screen;
        int hit = TabLayout.hit(inv.getGuiLeft(), inv.getGuiTop(), count, event.getMouseX(), event.getMouseY());
        if (hit < 0) {
            return;
        }
        event.setCanceled(true);
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        MenuWheel.open(menus[hit]);
    }
}
