package dev.movingcastle.castlelib.keys.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.movingcastle.castlelib.keys.KeyRule;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

/**
 * Client API: register a key under a rule so it is available only when it would do something (unavailable keys are
 * hidden from Controls and take no part in conflicts; their saved binding is kept). Call from the mod bus
 * {@code RegisterKeyMappingsEvent} handler. Client only: the server-side flag API is {@code keys.CastleKeys}.
 */
public final class CastleKeys {
    /** A menu for the menu key, radial and inventory tabs (P2 reads these). */
    public record Menu(ResourceLocation id, Component title, ItemStack icon, KeyRule rule, Runnable open,
                       @Nullable KeyMapping legacy) {
    }

    private static final Map<ResourceLocation, Menu> MENUS = new LinkedHashMap<>();

    private CastleKeys() {
    }

    /** Registers {@code mapping} and puts it under {@code rule}. */
    public static void register(RegisterKeyMappingsEvent event, KeyMapping mapping, KeyRule rule) {
        gate(mapping, rule, false);
        event.register(mapping);
    }

    /**
     * Stores a menu and registers its legacy key (if any), gated by the menu's rule and hidden unless the client config
     * line {@code showLegacyMenuKeys} is true. The legacy key must default to {@link InputConstants#UNKNOWN}.
     */
    public static void registerMenu(RegisterKeyMappingsEvent event, ResourceLocation id, Component title, ItemStack icon,
                                    KeyRule rule, Runnable open, @Nullable KeyMapping legacy) {
        if (legacy != null) {
            if (!legacy.getDefaultKey().equals(InputConstants.UNKNOWN)) {
                throw new IllegalArgumentException("Legacy menu key " + legacy.getName() + " must be unbound by default"
                        + " (InputConstants.UNKNOWN), but defaults to " + legacy.getDefaultKey().getName());
            }
            gate(legacy, rule, true);
            event.register(legacy);
        }
        MENUS.put(id, new Menu(id, title, icon, rule, open, legacy));
    }

    /** The registered menus, in registration order. */
    public static List<Menu> menus() {
        return Collections.unmodifiableList(new ArrayList<>(MENUS.values()));
    }

    /** Whether the key would do something now (an ungated key is always available). */
    public static boolean isAvailable(KeyMapping mapping) {
        return !(mapping.getKeyConflictContext() instanceof GatedContext g) || g.open();
    }

    static boolean isGated(KeyMapping mapping) {
        return mapping.getKeyConflictContext() instanceof GatedContext;
    }

    private static void gate(KeyMapping mapping, KeyRule rule, boolean legacy) {
        if (mapping.getKeyConflictContext() instanceof GatedContext) {
            throw new IllegalStateException("Key " + mapping.getName() + " is already gated");
        }
        mapping.setKeyConflictContext(new GatedContext(rule, mapping.getKeyConflictContext(), legacy));
    }
}
