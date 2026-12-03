package dev.movingcastle.castlelib.world.brain;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import java.util.List;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.world.entity.Mob;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * {@code /castlelib brain status} and {@code /castlelib brain chunk} (op level 2), under the root literal the portals command
 * also uses (Brigadier merges them). Registered on its own: the portals command needs Sable, this one does not.
 */
public final class BrainCommands {
    private static final int OP_LEVEL = 2;

    private BrainCommands() {
    }

    static void init() {
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> register(e.getDispatcher()));
    }

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("castlelib").then(Commands.literal("brain")
                .requires(src -> src.hasPermission(OP_LEVEL))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
                .then(Commands.literal("chunk").executes(ctx -> chunk(ctx.getSource())))
                .then(Commands.literal("dryrun").then(Commands.argument("event", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                        .suggests((ctx, b) -> net.minecraft.commands.SharedSuggestionProvider.suggestResource(
                                dev.movingcastle.castlelib.world.brain.event.EventTables.all().stream().map(n -> n.id()), b))
                        .then(Commands.argument("pos", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                .executes(ctx -> dryRun(ctx.getSource(),
                                        net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "event"),
                                        net.minecraft.commands.arguments.coordinates.BlockPosArgument.getBlockPos(ctx, "pos"))))))
                .then(Commands.literal("trace").then(Commands.argument("entity", EntityArgument.entity())
                        .executes(ctx -> trace(ctx.getSource(), EntityArgument.getEntity(ctx, "entity")))))));
    }

    /** Prints who an event would cast at a spot and which guard would block it; changes nothing. */
    private static int dryRun(CommandSourceStack src, net.minecraft.resources.ResourceLocation eventId, BlockPos pos) {
        var named = dev.movingcastle.castlelib.world.brain.event.EventTables.get(eventId);
        if (named == null) {
            say(src, "No event instance " + eventId);
            return 0;
        }
        List<String> lines = dev.movingcastle.castlelib.world.brain.event.EventRunner.dryRun(src.getLevel(), named, net.minecraft.world.phys.Vec3.atCenterOf(pos));
        lines.forEach(l -> say(src, l));
        return lines.size();
    }

    private static int trace(CommandSourceStack src, Entity entity) {
        if (!(entity instanceof Mob mob)) {
            say(src, "Not a mob: " + entity.getName().getString());
            return 0;
        }
        Order current = BrainOrders.current(mob);
        say(src, "#" + mob.getId() + " " + BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()) + ": mode "
                + WorldBrainTables.modeOf(mob.getType()).getSerializedName() + ", kept " + KeptAnimals.isKept(mob)
                + ", order " + (current == null ? "none" : current.kind() + " " + current.pos() + " amount " + current.amount()
                + " speed " + current.speed() + " delay " + current.startDelay() + " expiry " + current.expiry()));
        List<String> lines = BrainOrders.trace(mob);
        for (String line : lines) {
            say(src, "  " + line);
        }
        return lines.size();
    }

    private static int status(CommandSourceStack src) {
        say(src, "World brain: switch " + (WorldBrain.switchOn() ? "on" : "off")
                + (WorldBrain.onGameTestServer() ? " (GameTest server: off unless a test turns a level on)" : "")
                + "; " + WorldBrainTables.modeEntryCount() + " mode entries, " + WorldBrainTables.dimensionEntryCount() + " dimensions listed");
        for (ServerLevel level : src.getServer().getAllLevels()) {
            say(src, "  " + level.dimension().location() + ": table " + (WorldBrainTables.dimensionEnabled(level.dimension().location()) ? "on" : "off")
                    + ", " + (WorldBrain.active(level) ? "active" : "idle")
                    + ", indexed " + BrainIndex.count(level)
                    + " (directed " + BrainIndex.count(level, BrainMode.DIRECTED) + ", observed " + BrainIndex.count(level, BrainMode.OBSERVED) + ")");
        }
        long mean = BrainIndex.meanCrossingNanos();
        say(src, "  chunk crossings counted: " + BrainIndex.crossings()
                + (BrainIndex.timing() ? ", mean " + (mean < 0 ? "n/a" : mean + " ns") : ", timing off"));
        for (BrainClock.Allowance a : BrainClock.Allowance.values()) {
            BrainClock.Use u = BrainClock.use(a);
            say(src, "  allowance " + a.name().toLowerCase(java.util.Locale.ROOT) + ": queued " + BrainClock.pending(a) + ", worked " + u.ticks()
                    + " ticks, " + u.items() + " items, mean " + u.meanNanos() / 1000 + " us, p99 " + u.p99Nanos() / 1000 + " us, max " + u.maxNanos() / 1000
                    + " us (box " + BrainClock.BOX_NANOS / 1000 + " us, server " + BrainClock.SERVER_NANOS_PER_SECOND / 1000 + " us/s)");
        }
        say(src, "  events: " + dev.movingcastle.castlelib.world.brain.event.EventRunner.runningCount() + " running, herd flights started "
                + dev.movingcastle.castlelib.world.brain.event.EventRunner.started(dev.movingcastle.castlelib.world.brain.event.HerdFlightKind.ID)
                + "; sampler wakes " + dev.movingcastle.castlelib.world.brain.event.HerdSampler.wakes() + ", gathers "
                + dev.movingcastle.castlelib.world.brain.event.HerdSampler.gathers() + ", members sampled "
                + dev.movingcastle.castlelib.world.brain.event.HerdSampler.sampled());
        say(src, "  scavenger gatherings started " + dev.movingcastle.castlelib.world.brain.event.EventRunner.started(
                dev.movingcastle.castlelib.world.brain.event.ScavengerGatheringKind.ID) + "; live carcasses" + carcassCounts(src));
        say(src, "  ordered mobs held: " + BrainOrders.heldCount() + ", most path requests in one tick: " + BrainOrders.maxStartsPerTick());
        return 1;
    }

    private static String carcassCounts(CommandSourceStack src) {
        StringBuilder sb = new StringBuilder();
        for (ServerLevel level : src.getServer().getAllLevels()) {
            sb.append(' ').append(level.dimension().location()).append('=')
                    .append(dev.movingcastle.castlelib.world.brain.event.Carcasses.count(level));
        }
        return sb.toString();
    }

    private static int chunk(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        ChunkPos pos = new ChunkPos(BlockPos.containing(src.getPosition()));
        int[] ids = BrainIndex.idsIn(level, pos.toLong());
        say(src, "Chunk " + pos + " in " + level.dimension().location() + ": " + ids.length + " indexed");
        for (int id : ids) {
            Entity e = level.getEntity(id);
            say(src, "  #" + id + " " + (e == null ? "(gone)" : BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()) + " at " + e.blockPosition().toShortString()));
        }
        for (var c : dev.movingcastle.castlelib.world.brain.event.Carcasses.inChunk(level, pos.toLong())) {
            say(src, "  carcass " + c.key() + " at " + BlockPos.containing(c.pos).toShortString() + ", mass " + String.format("%.2f", c.mass)
                    + ", signal " + String.format("%.2f", c.signal(level.getGameTime())) + ", killer " + (c.killer == null ? "none" : c.killer)
                    + (c.gathered() ? ", gathered" : ""));
        }
        return ids.length;
    }

    private static void say(CommandSourceStack src, String text) {
        src.sendSuccess(() -> Component.literal(text), false);
    }
}
