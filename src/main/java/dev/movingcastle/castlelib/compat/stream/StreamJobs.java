package dev.movingcastle.castlelib.compat.stream;

import com.leclowndu93150.thaumaturge.content.aura.node.BlockNode;
import com.leclowndu93150.thaumaturge.content.world.tree.BlockSilverwoodNodeLog;
import dev.movingcastle.castlelib.compat.stream.dt.DtTree;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * The running unmakings (server only). A job removes its blocks top down, up to {@link #PER_TICK} a tick, a new layer no sooner
 * than {@link #LAYER_GAP} ticks after the last began. The level tick listener is registered only while a job runs (idle costs
 * nothing, as {@code physiology/BodyClock}); a job is dropped on the unload of its base chunk and on server stop (a part tree
 * is left for normal play: leaves decay, branches stay).
 */
public final class StreamJobs {
    public static final int PER_TICK = 16;
    public static final int LAYER_GAP = 2;

    private static final class Job {
        ServerLevel level;
        Player player;
        StreamPlan plan;
        List<StreamPlan.Entry> entries;
        /** Per entry: the silk drops of a leaf, read before anything was removed (null for other kinds). */
        List<List<ItemStack>> leafDrops = new ArrayList<>();
        LongOpenHashSet remaining = new LongOpenHashSet();
        ItemStack silk;
        ResourceLocation wanted;
        Item offItem;
        int idx;
        boolean layerOpen;
        int layerY;
        long layerStart = Long.MIN_VALUE / 2;
        final List<ItemStack> drops = new ArrayList<>();
        double sx;
        double sy;
        double sz;
        int n;
        int skipped;
        int vanished;
    }

    /** Tests only: receives the nanoseconds each job's own step took in a level tick (null in play: no cost). */
    public static volatile java.util.function.LongConsumer tickTimer;

    private static final List<Job> JOBS = new ArrayList<>();
    private static StreamJobs instance;

    private StreamJobs() {
    }

    /** Starts an unmaking: one durability, the silk copy, the off-hand record. */
    public static void start(ServerLevel level, Player player, StreamPlan plan) {
        Job job = new Job();
        job.level = level;
        job.player = player;
        job.plan = plan;
        job.entries = new ArrayList<>(plan.entries());
        job.entries.sort(Comparator.<StreamPlan.Entry>comparingInt(e -> -e.pos().getY())
                .thenComparingInt(e -> e.kind() == StreamPlan.Kind.LEAF ? 0 : 1));
        for (StreamPlan.Entry e : job.entries) {
            job.remaining.add(e.pos().asLong());
        }
        ItemStack axe = player.getMainHandItem();
        job.silk = axe.copy();
        job.silk.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH), 1);
        for (StreamPlan.Entry e : job.entries) {
            List<ItemStack> read = null;
            if (e.kind() == StreamPlan.Kind.LEAF) {
                BlockState s = level.getBlockState(e.pos());
                read = s.getBlock() == e.block() ? Block.getDrops(s, level, e.pos(), level.getBlockEntity(e.pos()), player, job.silk) : List.of();
            }
            job.leafDrops.add(read);
        }
        ItemStack off = player.getOffhandItem();
        var offSpecies = StreamTiers.speciesForItem(off);
        if (offSpecies.isPresent() && !offSpecies.get().equals(plan.species())) {
            job.wanted = offSpecies.get();
            job.offItem = off.getItem();
        }
        axe.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
        JOBS.add(job);
        if (instance == null) {
            instance = new StreamJobs();
            NeoForge.EVENT_BUS.register(instance);
        }
    }

    /** True while a running job still holds a block at {@code pos} (a second chop there is ignored). */
    public static boolean claims(ServerLevel level, BlockPos pos) {
        long key = pos.asLong();
        for (Job j : JOBS) {
            if (j.level == level && j.remaining.contains(key)) {
                return true;
            }
        }
        return false;
    }

    /** Running jobs (tests: 0 when idle). */
    public static int running() {
        return JOBS.size();
    }

    /** Whether the tick listener is registered (tests: false when idle). */
    public static boolean listening() {
        return instance != null;
    }

    private static void stopIfIdle() {
        if (JOBS.isEmpty() && instance != null) {
            NeoForge.EVENT_BUS.unregister(instance);
            instance = null;
        }
    }

    @SubscribeEvent
    public void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        long now = level.getGameTime();
        for (Iterator<Job> it = JOBS.iterator(); it.hasNext(); ) {
            Job job = it.next();
            if (job.level != level) {
                continue;
            }
            boolean done;
            java.util.function.LongConsumer timer = tickTimer;
            long t0 = timer == null ? 0L : System.nanoTime();
            try {
                done = step(job, now);
            } catch (RuntimeException e) {
                org.slf4j.LoggerFactory.getLogger("castlelib/stream").warn("Castle Lib: unmaking dropped after an error", e);
                done = true;
            }
            if (timer != null) {
                timer.accept(System.nanoTime() - t0);
            }
            if (done) {
                it.remove();
            }
        }
        stopIfIdle();
    }

    @SubscribeEvent
    public void onChunkUnload(ChunkEvent.Unload event) {
        ChunkPos unloaded = event.getChunk().getPos();
        JOBS.removeIf(j -> j.level == event.getLevel() && new ChunkPos(j.plan.base()).equals(unloaded));
        stopIfIdle();
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        JOBS.clear();
        stopIfIdle();
    }

    private static boolean step(Job job, long now) {
        int budget = PER_TICK;
        while (job.idx < job.entries.size() && budget > 0) {
            StreamPlan.Entry e = job.entries.get(job.idx);
            int y = e.pos().getY();
            if (job.layerOpen && y != job.layerY) {
                flushLayer(job);
                job.layerOpen = false;
            }
            if (!job.layerOpen) {
                if (now - job.layerStart < LAYER_GAP) {
                    return false;
                }
                job.layerOpen = true;
                job.layerY = y;
                job.layerStart = now;
            }
            job.idx++;
            budget--;
            job.remaining.remove(e.pos().asLong());
            remove(job, e, job.leafDrops.get(job.idx - 1));
        }
        if (job.idx < job.entries.size()) {
            return false;
        }
        flushLayer(job);
        finish(job);
        return true;
    }

    private static BlockState replacement(BlockState old) {
        var fluid = old.getFluidState();
        return fluid.isEmpty() ? Blocks.AIR.defaultBlockState() : fluid.createLegacyBlock();
    }

    private static void remove(Job job, StreamPlan.Entry e, List<ItemStack> leafDrops) {
        ServerLevel level = job.level;
        BlockPos pos = e.pos();
        if (!level.isLoaded(pos)) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() != e.block()) {
            job.skipped++;
            if (e.kind() == StreamPlan.Kind.LEAF && state.isAir() && leafDrops != null) {
                // a leaf that decayed on its own once the branches above it went (Dynamic Trees leaves die without loot): it still
                // belongs to the unmaking, so its silk drop, read before anything was removed, is credited
                job.vanished++;
                leafDrops.forEach(d -> addDrop(job.drops, d));
                job.sx += pos.getX() + 0.5;
                job.sy += pos.getY() + 0.5;
                job.sz += pos.getZ() + 0.5;
                job.n++;
            }
            return;
        }
        if (e.kind() == StreamPlan.Kind.LEAF && leafDrops != null) {
            leafDrops.forEach(d -> addDrop(job.drops, d));
            level.setBlock(pos, replacement(state), 2);
        } else if (e.kind() == StreamPlan.Kind.DT_BRANCH) {
            DtTree.removeBranch(level, pos);
        } else {
            if (e.kind() == StreamPlan.Kind.LOG && state.getBlock() instanceof BlockSilverwoodNodeLog) {
                BlockNode.burstNode(level, pos);   // as on a player break (BlockSilverwoodNodeLog.java:73-74)
            }
            BlockEntity be = level.getBlockEntity(pos);
            for (ItemStack drop : Block.getDrops(state, level, pos, be, job.player, job.silk)) {
                addDrop(job.drops, drop);
            }
            level.setBlock(pos, replacement(state), 2);
        }
        job.sx += pos.getX() + 0.5;
        job.sy += pos.getY() + 0.5;
        job.sz += pos.getZ() + 0.5;
        job.n++;
    }

    private static void addDrop(List<ItemStack> into, ItemStack drop) {
        if (drop.isEmpty()) {
            return;
        }
        for (ItemStack have : into) {
            if (ItemStack.isSameItemSameComponents(have, drop)) {
                have.grow(drop.getCount());
                return;
            }
        }
        into.add(drop.copy());
    }

    private static void spawn(ServerLevel level, double x, double y, double z, List<ItemStack> stacks) {
        for (ItemStack s : stacks) {
            int left = s.getCount();
            while (left > 0) {
                int take = Math.min(left, s.getMaxStackSize());
                ItemStack part = s.copyWithCount(take);
                left -= take;
                level.addFreshEntity(new ItemEntity(level, x, y, z, part));
            }
        }
    }

    /** The layer's merged drops, at the layer's centre. */
    private static void flushLayer(Job job) {
        if (job.n > 0 && !job.drops.isEmpty()) {
            spawn(job.level, job.sx / job.n, job.sy / job.n, job.sz / job.n, job.drops);
        }
        job.drops.clear();
        job.sx = 0;
        job.sy = 0;
        job.sz = 0;
        job.n = 0;
    }

    private static void finish(Job job) {
        ServerLevel level = job.level;
        StreamPlan plan = job.plan;
        org.slf4j.LoggerFactory.getLogger("castlelib/stream").debug("Castle Lib: unmaking done at {}: {} blocks planned, {} already changed ({} leaves gone)",
                plan.base(), job.entries.size(), job.skipped, job.vanished);
        BlockPos base = plan.base();
        double bx = base.getX() + 0.5;
        double by = base.getY() + 0.5;
        double bz = base.getZ() + 0.5;
        if (plan.dt()) {
            DtTree.sweepShells(level, base, 3, 48);
            List<ItemStack> wood = new ArrayList<>();
            plan.wood().forEach(w -> addDrop(wood, w));
            spawn(level, bx, by, bz, wood);
            DtTree.revertSoil(level, plan.soil());
        }
        List<ItemStack> seed = new ArrayList<>();
        if (!plan.seed().isEmpty()) {
            seed.add(plan.seed().copy());
        } else if (!plan.dt() && plan.saplingItem() != null) {
            seed.add(new ItemStack(BuiltInRegistries.ITEM.get(plan.saplingItem())));
        }
        spawn(level, bx, by, bz, seed);
        StreamReplant.plant(level, job.player, plan, job.wanted, job.offItem);
    }
}
