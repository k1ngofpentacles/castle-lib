package dev.movingcastle.castlelib.keys.client;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.keys.GateLogic;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.options.controls.KeyBindsList;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * Controls screen: removes the entries of unavailable gated keys (and category headers left empty) once per screen open,
 * and adds the K3 button "Show unavailable keys". The K3 state lives in memory only: off at game start, never saved.
 * Uses access transformers (META-INF/accesstransformer.cfg), no mixin and no reflection.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class ControlsFilter {
    private static boolean showUnavailable;

    private ControlsFilter() {
    }

    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof KeyBindsScreen screen)) {
            return;
        }
        for (var listener : event.getListenersList()) {
            if (listener instanceof KeyBindsList list) {
                filter(list);
                if (System.getProperty("castlelib.debug.menus") != null) debugClashLog(list);
                break;
            }
        }
        event.addListener(button(screen));
    }

    /** Debug (castlelib.debug.controls=showall): the K3 state as the button would set it. */
    public static void debugShowAll(boolean on) {
        showUnavailable = on;
    }

    /** Debug: one line saying whether the visible sample key of a shared-default pair is marked as a clash. */
    private static void debugClashLog(KeyBindsList list) {
        net.minecraft.client.KeyMapping visible = null;
        net.minecraft.client.KeyMapping hidden = null;
        for (net.minecraft.client.KeyMapping m : Minecraft.getInstance().options.keyMappings) {
            if (m.getName().equals("key.castlelib.debug_clash_visible")) visible = m;
            if (m.getName().equals("key.castlelib.debug_clash_gated")) hidden = m;
        }
        net.minecraft.client.KeyMapping jump = Minecraft.getInstance().options.keyJump;
        StringBuilder with = new StringBuilder();
        for (net.minecraft.client.KeyMapping m : Minecraft.getInstance().options.keyMappings) {
            if (m != jump && jump.same(m)) with.append(m.getName()).append(' ');
        }
        com.mojang.logging.LogUtils.getLogger().info("[castlelib] debug clash check: key.jump shares a key with: {}", with);
        if (visible == null || hidden == null) {
            return;
        }
        boolean listed = false;
        for (KeyBindsList.Entry entry : list.children()) {
            if (entry instanceof KeyBindsList.KeyEntry k && k.key == visible) listed = true;
        }
        // same test the KeyEntryConflictMixin applies in KeyEntry.refreshEntry
        boolean clash = CastleKeys.isAvailable(visible) && CastleKeys.isAvailable(hidden) && visible.same(hidden);
        com.mojang.logging.LogUtils.getLogger().info("[castlelib] debug clash check: visible key listed={}, gated key available={}, "
                + "visible marked as clash={}", listed, CastleKeys.isAvailable(hidden), clash);
    }

    private static void filter(KeyBindsList list) {
        List<KeyBindsList.Entry> hidden = new ArrayList<>();
        for (KeyBindsList.Entry entry : list.children()) {
            if (entry instanceof KeyBindsList.KeyEntry key) {
                boolean gated = CastleKeys.isGated(key.key);
                if (!GateLogic.listed(gated, CastleKeys.isAvailable(key.key), showUnavailable)) {
                    hidden.add(entry);
                }
            }
        }
        for (KeyBindsList.Entry entry : hidden) {
            list.removeEntry(entry);
        }
        // A header with no key entry after it (the next entry is another header, or the list ends) goes too.
        List<KeyBindsList.Entry> entries = new ArrayList<>(list.children());
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i) instanceof KeyBindsList.CategoryEntry
                    && (i + 1 == entries.size() || entries.get(i + 1) instanceof KeyBindsList.CategoryEntry)) {
                list.removeEntry(entries.get(i));
            }
        }
    }

    /**
     * Top-left of the header, at (6, 6), 20 high, so it sits beside the centred title and clear of the footer buttons.
     * Its width is the label's, shrunk to the room left of the title; when the full label does not fit (small GUI width,
     * for instance GUI scale 4 at 854x480) the short label is used.
     */
    private static Button button(KeyBindsScreen screen) {
        Minecraft mc = Minecraft.getInstance();
        String base = showUnavailable ? "castlelib.keys.hide_unavailable" : "castlelib.keys.show_unavailable";
        int room = screen.width / 2 - mc.font.width(screen.getTitle()) / 2 - 6 - 6;
        Component label = Component.translatable(base);
        if (mc.font.width(label) + 12 > room) {
            label = Component.translatable(base + ".short");
        }
        int width = Math.max(30, Math.min(mc.font.width(label) + 12, room));
        return Button.builder(label, b -> {
            showUnavailable = !showUnavailable;
            mc.setScreen(new KeyBindsScreen(screen.lastScreen, mc.options));
        }).bounds(6, 6, width, 20).build();
    }
}
