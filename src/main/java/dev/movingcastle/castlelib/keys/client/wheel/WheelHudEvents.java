package dev.movingcastle.castlelib.keys.client.wheel;

import com.mojang.logging.LogUtils;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.hud.orb.client.OrbHud;
import dev.movingcastle.castlelib.keys.wheel.WheelPlacement;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.slf4j.Logger;

/**
 * Registers the dial's GUI layer, the row-push wrappers, the reload listener and the two layers that are left out while the
 * dial is open. All hooks verified in the NeoForge 21.1.265 sources (see the P2 notes).
 */
public final class WheelHudEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** The GUI layer id. */
    public static final ResourceLocation LAYER = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "menu_wheel");
    /** Thaumaturge Tinker's extra hearts row, left side (its {@code SoulHeartsHud.LAYER_ID}). */
    private static final ResourceLocation SOUL_HEARTS = ResourceLocation.fromNamespaceAndPath("thaumaturgetinker", "soul_hearts");

    private WheelHudEvents() {
    }

    /** A layer that moves {@code side} (-1 left, +1 right) by the dial's push while the wheel is open; vanilla's draw otherwise. */
    private static UnaryLayer pusher(int side) {
        return inner -> (gg, delta) -> {
            int dx = WheelHud.rowOffset(side);
            if (dx == 0) {
                inner.render(gg, delta);
                return;
            }
            gg.pose().pushPose();
            gg.pose().translate((float) dx, 0.0F, 0.0F);
            inner.render(gg, delta);
            gg.pose().popPose();
        };
    }

    private interface UnaryLayer extends java.util.function.UnaryOperator<LayeredDraw.Layer> {
    }

    @EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModBus {
        private ModBus() {
        }

        /** LOWEST: runs after other mods have registered their layers, so Tinker's soul hearts layer exists to be wrapped. */
        @SubscribeEvent(priority = EventPriority.LOWEST)
        public static void onLayers(RegisterGuiLayersEvent event) {
            event.registerAbove(VanillaGuiLayers.EXPERIENCE_BAR, LAYER, WheelRenderer::render);
            event.registerAbove(LAYER, OrbHud.LAYER, OrbHud::render);
            UnaryLayer left = pusher(-1);
            UnaryLayer right = pusher(1);
            event.wrapLayer(VanillaGuiLayers.PLAYER_HEALTH, left);
            event.wrapLayer(VanillaGuiLayers.ARMOR_LEVEL, left);
            event.wrapLayer(VanillaGuiLayers.FOOD_LEVEL, right);
            event.wrapLayer(VanillaGuiLayers.VEHICLE_HEALTH, right);
            event.wrapLayer(VanillaGuiLayers.AIR_LEVEL, right);
            if (ModList.get().isLoaded("thaumaturgetinker")) {
                try {
                    event.wrapLayer(SOUL_HEARTS, left);
                } catch (IllegalArgumentException ex) {
                    LOGGER.warn("[castlelib] Thaumaturge Tinker is loaded but its layer {} is not registered; its hearts row will not move", SOUL_HEARTS);
                }
            }
        }

        @SubscribeEvent
        public static void onReload(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener(new WheelLayout.Reloader());
        }
    }

    @EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
    public static final class GameBus {
        private GameBus() {
        }

        /** The level number and the held item's name stand where the title plate goes: left out while the dial is open (hotbar placement). */
        @SubscribeEvent
        public static void onLayerPre(RenderGuiLayerEvent.Pre event) {
            if (MenuWheel.isIdle()) {
                return;
            }
            ResourceLocation name = event.getName();
            if ((name.equals(VanillaGuiLayers.EXPERIENCE_LEVEL) || name.equals(VanillaGuiLayers.SELECTED_ITEM_NAME))
                    && MenuWheel.state().placement() == WheelPlacement.HOTBAR && WheelHud.open()) {
                event.setCanceled(true);
            }
        }
    }
}
