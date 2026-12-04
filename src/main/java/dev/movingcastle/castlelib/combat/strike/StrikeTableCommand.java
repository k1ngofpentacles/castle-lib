package dev.movingcastle.castlelib.combat.strike;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.combat.moveset.Moveset;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * {@code /castlelib strike table} (server, permission 2; lq-344 S2): tells a pack author every moveset's four inputs and
 * what the length rule made of them: id, kind, damage, stagger, step, reach, tracking, W, D, hold, and {@code override}
 * where the moveset's own numbers decided; then the catch-all items computed one by one.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class StrikeTableCommand {
    public static final int OP_LEVEL = 2;

    private StrikeTableCommand() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent e) {
        register(e.getDispatcher());
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("castlelib").then(Commands.literal("strike")
                .requires(src -> src.hasPermission(OP_LEVEL))
                .then(Commands.literal("table").executes(StrikeTableCommand::run))));
    }

    private static int run(CommandContext<CommandSourceStack> c) {
        List<String> lines = lines();
        for (String l : lines) {
            c.getSource().sendSuccess(() -> Component.literal(l), false);
        }
        return lines.size();
    }

    /** The printed table, one string per line (pure over the current table; tests). */
    public static List<String> lines() {
        StrikeTable t = StrikeTable.current();
        List<String> out = new ArrayList<>();
        out.add("strike table: moveset | kind | damage | stagger | step | reach | tracking | W | D | hold");
        for (StrikeTable.ClassRow r : t.classes()) {
            out.add(line(r.moveset().id().toString(), r.moveset(), r.computed()));
        }
        if (!t.perItem().isEmpty()) {
            out.add("catch-all items, computed from their own attributes:");
            for (StrikeTable.ItemRow r : t.perItem()) {
                out.add(line(BuiltInRegistries.ITEM.getKey(r.item()).toString(), r.moveset(), r.computed()));
            }
        }
        return out;
    }

    private static String line(String name, Moveset m, StrikeRules.Computed c) {
        StrikeSpec s = c.spec();
        return String.format(Locale.ROOT, "%s | %s | dmg %.2f | stagger %.1f | step %d | reach %.1f | track %.0f | W %d | D %d | hold %d%s",
                name, m.kind(), c.damage(), c.stagger(), c.step(), c.reach(), c.tracking(), s.windup(), s.delivery(), s.hold(),
                s.override() ? " | override (rule: W " + c.ruleWindup() + ")" : "");
    }
}
