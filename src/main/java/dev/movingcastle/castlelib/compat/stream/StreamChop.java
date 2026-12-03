package dev.movingcastle.castlelib.compat.stream;

import com.leclowndu93150.thaumaturge.content.eldritch.labyrinth.LabyrinthService;
import dev.movingcastle.castlelib.compat.stream.dt.DtTree;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * The unmaking chop (part 2): one break listener at HIGHEST that also takes cancelled events, so Sable Trees' RootGate (also
 * HIGHEST, registered in either order), ThickCut, Sable Trees' own fall and Burrowing never act on the break it takes. On a
 * standing natural tree broken with the stream axe it starts a {@link StreamJobs} job and cancels the event whatever its flag
 * was; otherwise it does nothing at all (council 2026-12-03-axe, "Ruling" 1 and "Facts list for a builder (part 2)").
 */
public final class StreamChop {
    public static final int MAX_LOGS = 256;
    public static final int MAX_LEAVES = 1024;

    private static Consumer<BlockEvent.BreakEvent> listener;

    private StreamChop() {
    }

    /** Registers the listener (called from {@link StreamBootstrap#init}). */
    public static synchronized void register() {
        if (listener == null) {
            listener = StreamChop::onBreak;
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, true, BlockEvent.BreakEvent.class, listener);
        }
    }

    /** Tests: removes our listener (so another mod's gate can be seen alone); {@link #register()} puts it back. */
    public static synchronized void unregisterForTest() {
        if (listener != null) {
            NeoForge.EVENT_BUS.unregister(listener);
            listener = null;
        }
    }

    /** Tests: moves our listener behind every other HIGHEST listener registered so far. */
    public static synchronized void reregisterForTest() {
        if (listener != null) {
            NeoForge.EVENT_BUS.unregister(listener);
            listener = null;
        }
        register();
    }

    private static boolean isLoaded(String mod) {
        return ModList.get() != null && ModList.get().isLoaded(mod);
    }

    private static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Player player = event.getPlayer();
        if (player == null || player.isShiftKeyDown() || player.isCreative() || !StreamGate.isStreamAxe(player.getMainHandItem())) {
            return;
        }
        BlockPos pos = event.getPos();
        if (StreamJobs.claims(level, pos)) {
            event.setCanceled(true);   // a block of a tree already coming down: no second job, no normal break
            return;
        }
        BlockState state = event.getState();
        boolean dtPart = StreamGate.dtLoaded() && DtTree.isDtPart(state);
        boolean otherLog = !dtPart && StreamGate.sableTreesLoaded() && SableTreesLink.isTreeLog(state);
        if (!dtPart && !otherLog) {
            return;
        }
        if (isLoaded("sable") && SableBodyLink.inBody(level, pos)) {
            return;
        }
        if (hallGuarded(level, pos)) {
            return;
        }
        Optional<StreamPlan> plan = dtPart
                ? DtTree.plan(level, pos, silkProbe(player), MAX_LOGS, MAX_LEAVES)
                : SableTreesLink.plan(level, pos, MAX_LOGS, MAX_LEAVES);
        if (plan.isEmpty()) {
            return;
        }
        StreamJobs.start(level, player, plan.get());
        event.setCanceled(true);
    }

    /** A silk-touch copy of the axe, for the one DT wood read made at planning ({@code Species.getBranchesDrops}). */
    private static ItemStack silkProbe(Player player) {
        ItemStack copy = player.getMainHandItem().copy();
        copy.enchant(player.level().registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH), 1);
        return copy;
    }

    /**
     * Thaumaturge's hall guard (HallProtection.Guard) is private, so the part of its test that is reachable is used: a labyrinth
     * record at the block in a contested phase (charging or active). That is wider than the guard (which then asks the hall box
     * and the boss radius), so the chop stands aside there and the normal break, with the guard's own refusal, runs.
     */
    private static boolean hallGuarded(ServerLevel level, BlockPos pos) {
        return LabyrinthService.find(level, pos).map(r -> r.state().phase().isContested()).orElse(false);
    }
}
