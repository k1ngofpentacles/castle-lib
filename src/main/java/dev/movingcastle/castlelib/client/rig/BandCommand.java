package dev.movingcastle.castlelib.client.rig;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.physiology.BodyBand;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/**
 * Rig P4c debug: client command {@code /castlelib band <fresh|worn|spent|surge|crash> [cold] [hot]} sets the local player's
 * band byte on this client only (no server effect; the server's next change overwrites it). For harness shots and tuning.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class BandCommand {
    private static final String[] BANDS = {"fresh", "worn", "spent", "surge", "crash"};

    private BandCommand() {
    }

    @SubscribeEvent
    public static void onRegister(RegisterClientCommandsEvent event) {
        var band = Commands.argument("band", StringArgumentType.word())
                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(BANDS, b))
                .executes(c -> run(c, false, false))
                .then(Commands.literal("cold").executes(c -> run(c, true, false))
                        .then(Commands.literal("hot").executes(c -> run(c, true, true))))
                .then(Commands.literal("hot").executes(c -> run(c, false, true)));
        event.getDispatcher().register(Commands.literal("castlelib").then(Commands.literal("band").then(band)));
    }

    private static int run(CommandContext<CommandSourceStack> c, boolean cold, boolean hot) {
        String name = StringArgumentType.getString(c, "band");
        int idx = -1;
        for (int i = 0; i < BANDS.length; i++) {
            if (BANDS[i].equals(name)) idx = i;
        }
        var player = Minecraft.getInstance().player;
        if (idx < 0 || player == null) {
            c.getSource().sendFailure(Component.literal("band must be one of fresh worn spent surge crash"));
            return 0;
        }
        BodyBand.debugSetLocal(player.getId(), BodyBand.pack(idx, cold, hot));
        c.getSource().sendSuccess(() -> Component.literal("band " + name + (cold ? " cold" : "") + (hot ? " hot" : "") + " (client only)"), false);
        return 1;
    }
}
