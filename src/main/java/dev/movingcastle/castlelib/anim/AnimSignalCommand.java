package dev.movingcastle.castlelib.anim;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.api.anim.AnimSignals;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Collection;
import java.util.function.Consumer;

/**
 * Animation batch 1 needs, item 5 (council anim-1 ruling 3: commands never fill the tell layer): the honest author path for
 * a tell clip, a <b>server</b> command {@code /castlelib signal <targets> <signal> [<ticks>] [<arg>]} (permission 2) under the
 * same root literal as {@code BrainCommands}. {@code signal} is not a client literal of {@code /castlelib anim}, so the client
 * hands the line to the server. It calls {@link AnimSignals#send}, or {@link AnimSignals#hold} when the signal's def is a hold.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class AnimSignalCommand {
    public static final int OP_LEVEL = 2;
    /** Duration when none is typed and the signal is not a hold (a hold defaults to its def's {@code max_ticks}). */
    public static final int DEFAULT_TICKS = 20;

    private AnimSignalCommand() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent e) {
        register(e.getDispatcher());
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        RequiredArgumentBuilder<CommandSourceStack, ResourceLocation> sig = Commands.argument("signal", ResourceLocationArgument.id())
                .suggests((c, b) -> SharedSuggestionProvider.suggestResource(AnimSignalRegistry.table().ids(), b))
                .executes(c -> run(c, -1, 0))
                .then(Commands.argument("ticks", IntegerArgumentType.integer(1, AnimSignalDef.MAX_MAX_TICKS))
                        .executes(c -> run(c, IntegerArgumentType.getInteger(c, "ticks"), 0))
                        .then(Commands.argument("arg", IntegerArgumentType.integer(0, 255))
                                .executes(c -> run(c, IntegerArgumentType.getInteger(c, "ticks"), IntegerArgumentType.getInteger(c, "arg")))));
        dispatcher.register(Commands.literal("castlelib").then(Commands.literal("signal")
                .requires(src -> src.hasPermission(OP_LEVEL))
                .then(Commands.argument("targets", EntityArgument.entities()).then(sig))));
    }

    private static int run(CommandContext<CommandSourceStack> c, int ticks, int arg) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        ResourceLocation id = ResourceLocationArgument.getId(c, "signal");
        int reached = send(EntityArgument.getEntities(c, "targets"), id, ticks, arg, msg -> src.sendFailure(Component.literal(msg)));
        if (reached > 0) src.sendSuccess(() -> Component.literal("signal " + id + " sent to " + reached + (reached == 1 ? " entity" : " entities")), true);
        return reached;
    }

    /**
     * The command's work, apart from the chat plumbing: sends {@code signal} to each target and returns how many it reached.
     * {@code ticks} below 1 = the default (the def's {@code max_ticks} for a hold, {@link #DEFAULT_TICKS} otherwise). An
     * unknown signal sends nothing and says so to {@code fail}.
     */
    public static int send(Collection<? extends Entity> targets, ResourceLocation signal, int ticks, int arg, Consumer<String> fail) {
        AnimSignalDef def = AnimSignalRegistry.def(signal);
        if (def == null) {
            fail.accept("unknown signal " + signal + " (the registered ones complete the argument)");
            return 0;
        }
        int duration = ticks >= 1 ? ticks : def.hold() ? def.maxTicks() : DEFAULT_TICKS;
        int reached = 0;
        for (Entity t : targets) {
            if (def.hold() ? AnimSignals.hold(t, signal, duration, arg) : AnimSignals.send(t, signal, duration, arg)) reached++;
        }
        if (reached == 0) fail.accept("signal " + signal + " reached nobody (no target was a loaded entity)");
        return reached;
    }
}
