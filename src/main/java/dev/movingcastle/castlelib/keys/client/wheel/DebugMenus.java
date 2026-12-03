package dev.movingcastle.castlelib.keys.client.wheel;

import dev.movingcastle.castlelib.keys.KeyRule;
import dev.movingcastle.castlelib.keys.client.CastleKeys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

/**
 * Sample menus for the harness, only when the JVM property {@code castlelib.debug.menus=<n>} (1 to 8) is set. Each opens
 * the inventory screen. Nothing registers without the property.
 */
final class DebugMenus {
    static final String PROPERTY = "castlelib.debug.menus";

    private DebugMenus() {
    }

    static void register(RegisterKeyMappingsEvent event) {
        String raw = System.getProperty(PROPERTY);
        if (raw == null) {
            return;
        }
        int n;
        try {
            n = Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return;
        }
        n = Math.max(0, Math.min(8, n));
        var icons = new net.minecraft.world.item.Item[] {Items.COMPASS, Items.BOOK, Items.CLOCK, Items.SPYGLASS,
                Items.LANTERN, Items.ENDER_EYE, Items.RECOVERY_COMPASS, Items.AMETHYST_SHARD};
        for (int i = 0; i < n; i++) {
            CastleKeys.registerMenu(event, ResourceLocation.fromNamespaceAndPath("castlelib", "debug_menu_" + (i + 1)),
                    Component.literal("Sample menu " + (i + 1)), new ItemStack(icons[i]), KeyRule.always(),
                    DebugMenus::openInventory, null);
        }
    }

    private static void openInventory() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.setScreen(new InventoryScreen(mc.player));
        }
    }
}
