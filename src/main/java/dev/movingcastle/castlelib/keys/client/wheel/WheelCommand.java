package dev.movingcastle.castlelib.keys.client.wheel;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import dev.movingcastle.castlelib.hud.orb.client.OrbHud;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.movingcastle.castlelib.CastleLib;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/**
 * Harness debug, client side only: {@code /castlelib wheel scroll <notches>} turns the open iris; {@code /castlelib wheel open <dirDeg|none>} holds the wheel open until
 * {@code /castlelib wheel close}; {@code /castlelib controls} opens the Controls screen; {@code /castlelib orb <n>} shows the
 * temperature orb's debug state n of {@code -Dcastlelib.debug.orb} (-1: back to the time steps).
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class WheelCommand {
    private WheelCommand() {
    }

    @SubscribeEvent
    public static void onRegister(RegisterClientCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> wheel = Commands.literal("wheel")
                .then(Commands.literal("open")
                        .then(Commands.literal("none").executes(c -> open(c.getSource(), Double.NaN)))
                        .then(Commands.argument("dirDeg", DoubleArgumentType.doubleArg(-90, 90))
                                .executes(c -> open(c.getSource(), DoubleArgumentType.getDouble(c, "dirDeg")))))
                .then(Commands.literal("scroll").then(Commands.argument("notches", IntegerArgumentType.integer(-8, 8)).executes(c -> {
                    int k = IntegerArgumentType.getInteger(c, "notches");
                    for (int i = 0; i < Math.abs(k); i++) {
                        MenuWheel.scroll(k > 0 ? 1.0 : -1.0);
                    }
                    return 1;
                })))
                .then(Commands.literal("close").executes(c -> {
                    MenuWheel.debugClose();
                    return 1;
                }));
        event.getDispatcher().register(Commands.literal("castlelib").then(wheel));
        event.getDispatcher().register(Commands.literal("castlelib").then(Commands.literal("controls").executes(c -> {
            Minecraft mc = Minecraft.getInstance();
            // set next frame: the chat screen closes after the command runs and would replace this screen
            mc.tell(() -> mc.setScreen(new KeyBindsScreen(null, mc.options)));
            return 1;
        })));
        event.getDispatcher().register(Commands.literal("castlelib").then(Commands.literal("orb")
                .then(Commands.argument("state", IntegerArgumentType.integer(-1, 63)).executes(c -> {
                    if (!OrbHud.debugState(IntegerArgumentType.getInteger(c, "state"))) {
                        c.getSource().sendFailure(Component.literal("no such orb state (set -Dcastlelib.debug.orb=<states>)"));
                        return 0;
                    }
                    return 1;
                }))));
    }

    private static int open(CommandSourceStack source, double dir) {
        if (!MenuWheel.debugOpen(dir)) {
            source.sendFailure(Component.literal("no menu is available (set -Dcastlelib.debug.menus=<1-8>)"));
            return 0;
        }
        return 1;
    }
}
