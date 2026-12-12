package dev.movingcastle.castlelib.client.anim;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * The shape of {@code /castlelib anim ...} (part D), apart from what it does: names no client class, so the tests build it on a
 * server with stub {@link Actions}. {@link AnimCommand} supplies the real ones.
 *
 * <pre>
 * play &lt;clip&gt; [self|look]      stop [&lt;clip&gt; [self|look]]      scrub &lt;clip&gt; &lt;tick&gt; [self|look]
 * list [&lt;filter&gt;]              layers [self|look]               lint [&lt;clip&gt;]
 * signals                       set &lt;joint&gt; &lt;axis&gt; &lt;side&gt; &lt;deg&gt;     clear
 * crowd &lt;n 1-100&gt; [still|walk|walk_swing] [&lt;seconds 1-20&gt;]      crowd clear      (part E, the bench)
 * </pre>
 */
public final class AnimCommandTree {
    public static final String SELF = "self", LOOK = "look";
    public static final List<String> SIDES = List.of("right", "left", "both", "center");

    /** What each command does; {@code target} is {@link #SELF} or {@link #LOOK}; {@code clip} null means all. */
    public interface Actions {
        int play(CommandContext<CommandSourceStack> c, ResourceLocation clip, String target);

        int stop(CommandContext<CommandSourceStack> c, ResourceLocation clip, String target);

        int scrub(CommandContext<CommandSourceStack> c, ResourceLocation clip, double tick, String target);

        int list(CommandContext<CommandSourceStack> c, String filter);

        int layers(CommandContext<CommandSourceStack> c, String target);

        int lint(CommandContext<CommandSourceStack> c, ResourceLocation clip);

        int signals(CommandContext<CommandSourceStack> c);

        int set(CommandContext<CommandSourceStack> c, String joint, String axis, String side, float deg);

        int clear(CommandContext<CommandSourceStack> c);

        /** Part E: the crowd bench; {@code mode} is one of {@link AnimBenchMath#MODES}. */
        int crowd(CommandContext<CommandSourceStack> c, int n, String mode, int seconds);

        int crowdClear(CommandContext<CommandSourceStack> c);
    }

    /**
     * Batch 1 needs item 5 (council anim-1 ruling 3: commands never fill the tell layer): the chat line refusing a tell clip, or
     * null when {@code layer} may be played from a command. Pure, so the test needs no client.
     */
    public static String tellRefusal(String clipId, dev.movingcastle.castlelib.rig.anim.AnimClipDef.Layer layer) {
        if (layer != dev.movingcastle.castlelib.rig.anim.AnimClipDef.Layer.TELL) return null;
        return clipId + " is a tell clip: tell clips play only from a server signal. Send one with /castlelib signal <targets> <signal> [<ticks>] [<arg>]";
    }

    private interface Run {
        int run(CommandContext<CommandSourceStack> c, String target);
    }

    private AnimCommandTree() {
    }

    private static int rollHead(CommandContext<CommandSourceStack> c, boolean body) {
        RollHeadSwitch.body(body);
        c.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal("dodge roll head " + (body ? "body (carried by the body)" : "look (held on the look)")), false);
        return 1;
    }

    private static int groundFlag(CommandContext<CommandSourceStack> c, boolean on) {
        dev.movingcastle.castlelib.client.rig.RigGroundFlag.enabled(on);
        c.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal("clips that carry their own height (rolls, sprint): the leg ground contact is "
                + (on ? "scaled by 1 - their weight (flag honoured)" : "whole (flag ignored)")), false);
        return 1;
    }

    private static int rollWall(CommandContext<CommandSourceStack> c, boolean recovery) {
        dev.movingcastle.castlelib.combat.dodge.RollTravel.wallRecovery(recovery);
        c.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal("dodge roll at a wall: " + (recovery ? "the push stops and the roll goes to its recovery" : "the push stops and the roll plays on in place")), false);
        return 1;
    }

    public static LiteralArgumentBuilder<CommandSourceStack> build(Actions a, SuggestionProvider<CommandSourceStack> clips,
                                                                    SuggestionProvider<CommandSourceStack> joints, SuggestionProvider<CommandSourceStack> axes) {
        return Commands.literal("anim")
                .then(Commands.literal("play")
                        .then(withTarget(clipArg(clips), (c, t) -> a.play(c, ResourceLocationArgument.getId(c, "clip"), t))))
                .then(Commands.literal("stop")
                        .executes(c -> a.stop(c, null, SELF))
                        .then(withTarget(clipArg(clips), (c, t) -> a.stop(c, ResourceLocationArgument.getId(c, "clip"), t))))
                .then(Commands.literal("scrub")
                        .then(clipArg(clips)
                                .then(withTarget(Commands.argument("tick", DoubleArgumentType.doubleArg(0)),
                                        (c, t) -> a.scrub(c, ResourceLocationArgument.getId(c, "clip"), DoubleArgumentType.getDouble(c, "tick"), t)))))
                .then(Commands.literal("list")
                        .executes(c -> a.list(c, ""))
                        .then(Commands.argument("filter", StringArgumentType.greedyString())
                                .executes(c -> a.list(c, StringArgumentType.getString(c, "filter")))))
                .then(withTarget(Commands.literal("layers"), a::layers))
                .then(Commands.literal("lint")
                        .executes(c -> a.lint(c, null))
                        .then(clipArg(clips).executes(c -> a.lint(c, ResourceLocationArgument.getId(c, "clip")))))
                .then(Commands.literal("signals").executes(a::signals))
                .then(Commands.literal("rollwall") // PROVISIONAL(roll-wall-stop): at a wall the roll goes to its recovery (default) or plays on in place, for the comparison film
                        .then(Commands.literal("recovery").executes(c -> rollWall(c, true)))
                        .then(Commands.literal("inplace").executes(c -> rollWall(c, false))))
                .then(Commands.literal("groundflag") // DECIDED(roll-root-carries-ground, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)), DECIDED(cycle-root-carries-ground, USER 2026-12-12, It passes): the clips' root_carries_ground flag honoured (default) or ignored, for the comparison film
                        .then(Commands.literal("on").executes(c -> groundFlag(c, true)))
                        .then(Commands.literal("off").executes(c -> groundFlag(c, false))))
                .then(Commands.literal("rollhead") // PROVISIONAL(rollhead-switch): the dodge rolls' head on the look (default) or carried by the body, for a film comparison
                        .then(Commands.literal("look").executes(c -> rollHead(c, false)))
                        .then(Commands.literal("body").executes(c -> rollHead(c, true))))
                .then(Commands.literal("set")
                        .then(Commands.argument("joint", StringArgumentType.word()).suggests(joints)
                                .then(Commands.argument("axis", StringArgumentType.word()).suggests(axes)
                                        .then(Commands.argument("side", StringArgumentType.word())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(SIDES, b))
                                                .then(Commands.argument("deg", FloatArgumentType.floatArg(-360, 360))
                                                        .executes(c -> a.set(c, StringArgumentType.getString(c, "joint"), StringArgumentType.getString(c, "axis"),
                                                                StringArgumentType.getString(c, "side"), FloatArgumentType.getFloat(c, "deg"))))))))
                .then(Commands.literal("clear").executes(a::clear))
                .then(Commands.literal("crowd")
                        .then(Commands.literal("clear").executes(a::crowdClear))
                        .then(Commands.argument("n", IntegerArgumentType.integer(1, AnimBenchMath.MAX_N))
                                .executes(c -> a.crowd(c, IntegerArgumentType.getInteger(c, "n"), AnimBenchMath.WALK, AnimBenchMath.DEFAULT_SECONDS))
                                .then(Commands.argument("mode", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(AnimBenchMath.MODES, b))
                                        .executes(c -> a.crowd(c, IntegerArgumentType.getInteger(c, "n"), StringArgumentType.getString(c, "mode"), AnimBenchMath.DEFAULT_SECONDS))
                                        .then(Commands.argument("seconds", IntegerArgumentType.integer(1, AnimBenchMath.MAX_SECONDS))
                                                .executes(c -> a.crowd(c, IntegerArgumentType.getInteger(c, "n"), StringArgumentType.getString(c, "mode"),
                                                        IntegerArgumentType.getInteger(c, "seconds")))))));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, ResourceLocation> clipArg(SuggestionProvider<CommandSourceStack> clips) {
        return Commands.argument("clip", ResourceLocationArgument.id()).suggests(clips);
    }

    /** Runs on {@code self} as it stands, or on {@code self} / {@code look} given as the last word. */
    private static <T extends ArgumentBuilder<CommandSourceStack, T>> T withTarget(T node, Run run) {
        node.executes(c -> run.run(c, SELF));
        node.then(Commands.literal(SELF).executes(c -> run.run(c, SELF)));
        node.then(Commands.literal(LOOK).executes(c -> run.run(c, LOOK)));
        return node;
    }
}
