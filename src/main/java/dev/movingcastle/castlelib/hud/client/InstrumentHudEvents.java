package dev.movingcastle.castlelib.hud.client;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.hud.HudConfig;
import java.util.function.UnaryOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/**
 * Wraps the four vanilla rows. Registered at the default (NORMAL) priority; the dial's {@code WheelHudEvents} registers at LOWEST
 * and wraps after us, so its row pushers stay outermost (a later {@code wrapLayer} wraps the earlier one) and still move our rows.
 */
public final class InstrumentHudEvents {
    private InstrumentHudEvents() {
    }

    private interface RowDraw {
        void draw(net.minecraft.client.gui.GuiGraphics gg, net.minecraft.client.DeltaTracker delta, Minecraft mc, Player p);
    }

    /**
     * Option off: the vanilla layer. On: vanilla's gate ({@code canHurtPlayer} for air; the health group is gated by vanilla
     * outside the layer) and ours instead of the inner layer.
     */
    private static UnaryOperator<LayeredDraw.Layer> wrap(RowDraw draw, boolean gateHurt) {
        return inner -> (gg, delta) -> {
            if (!HudConfig.instruments()) {
                inner.render(gg, delta);
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            if (!(mc.getCameraEntity() instanceof Player p)) {
                return;
            }
            if (gateHurt && (mc.gameMode == null || !mc.gameMode.canHurtPlayer())) {
                return;
            }
            draw.draw(gg, delta, mc, p);
        };
    }

    @EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModBus {
        private ModBus() {
        }

        @SubscribeEvent
        public static void onReload(net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent event) {
            event.registerReloadListener(new InstrumentStyle.Reloader());
        }

        @SubscribeEvent
        public static void onLayers(RegisterGuiLayersEvent event) {
            event.wrapLayer(VanillaGuiLayers.PLAYER_HEALTH, wrap(InstrumentHud::health, false));
            event.wrapLayer(VanillaGuiLayers.ARMOR_LEVEL, wrap(InstrumentHud::armor, false));
            event.wrapLayer(VanillaGuiLayers.FOOD_LEVEL, wrap(InstrumentHud::food, false));
            event.wrapLayer(VanillaGuiLayers.AIR_LEVEL, wrap(InstrumentHud::air, true));
        }
    }
}
