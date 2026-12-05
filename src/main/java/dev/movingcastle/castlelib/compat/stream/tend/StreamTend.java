package dev.movingcastle.castlelib.compat.stream.tend;

import com.leclowndu93150.thaumaturge.content.particle.BubbleParticleOptions;
import dev.movingcastle.castlelib.compat.stream.StreamGate;
import dev.movingcastle.castlelib.compat.stream.StreamTiers;
import dev.movingcastle.castlelib.compat.stream.StreamVis;
import dev.movingcastle.castlelib.compat.stream.tend.dt.DtTend;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * Tending the sapling (part 3 of the Axe of the Stream): while the player holds use with the axe aimed at a sapling, vis from the
 * land's aura is poured into it, step by step. The target is fixed when the hold starts. Server side only, driven by the use events
 * themselves (the host axe's {@code onUseTick} magnet keeps running: nothing here cancels an event). State exists only while a
 * hold is tending; no tick listener of our own, the map is empty (and the Tick handler returns at once) otherwise.
 *
 * <p>A step: step 1 turns the sapling into a young tree (DT {@code transitionToTree}; vanilla {@code advanceTree}, which a vanilla
 * sapling needs twice, the first only changing its stage). Each later DT step is paid, then pulses the tree once a tick until the
 * base trunk radius is one larger, then a pause. Numbers: {@link StreamTuning}. Each vanilla {@code advanceTree} is one paid step
 * at the plain tier, with the same pause.
 */
public final class StreamTend {
    private enum Phase { START, PULSING, PAUSE }

    private static final class State {
        BlockPos pos;
        ResourceLocation species;   // null: vanilla sapling
        Block block;                // the block at pos when the hold started (vanilla check)
        float stepVis;
        int step;                   // steps completed
        Phase phase = Phase.START;
        int pauseLeft;
        int pulses;
        int bursts;                 // bursts of this ring without the ring so far
        boolean resume;             // the pause that ends goes back to pulsing the same ring
        int startRadius;
        int offTicks;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static boolean registered;

    private StreamTend() {
    }

    /** Registers the listeners (called from {@code StreamBootstrap.init}). */
    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;
        NeoForge.EVENT_BUS.addListener(StreamTend::onStart);
        NeoForge.EVENT_BUS.addListener(StreamTend::onTick);
        NeoForge.EVENT_BUS.addListener(StreamTend::onStop);
        NeoForge.EVENT_BUS.addListener(StreamTend::onFinish);
        NeoForge.EVENT_BUS.addListener(StreamTend::onLogout);
        NeoForge.EVENT_BUS.addListener(StreamTend::onDeath);
        NeoForge.EVENT_BUS.addListener(StreamTend::onDimension);
        NeoForge.EVENT_BUS.addListener(StreamTend::onServerStopped);
    }

    /** Tests: is this player tending now. */
    public static boolean isTending(Player player) {
        return STATES.containsKey(player.getUUID());
    }

    /** Tests: steps completed in the current hold, -1 when not tending. */
    public static int steps(Player player) {
        State s = STATES.get(player.getUUID());
        return s == null ? -1 : s.step;
    }

    // ---- events ------------------------------------------------------------------------------------------------------

    static void onStart(LivingEntityUseItemEvent.Start event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !StreamGate.isStreamAxe(event.getItem())) {
            return;
        }
        STATES.remove(player.getUUID());
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        HitResult hit = dev.movingcastle.castlelib.rig.RigEye.pick(player, player.blockInteractionRange());
        if (!(hit instanceof BlockHitResult block) || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }
        BlockPos pos = block.getBlockPos();
        BlockState state = level.getBlockState(pos);
        State s = new State();
        s.pos = pos.immutable();
        s.block = state.getBlock();
        if (StreamGate.dtLoaded() && DtTend.saplingSpecies(state).isPresent()) {
            s.species = DtTend.saplingSpecies(state).get();
            s.stepVis = StreamTiers.tendStepVis(StreamTiers.tierOf(s.species));
        } else if (state.is(BlockTags.SAPLINGS) && state.getBlock() instanceof SaplingBlock) {
            s.stepVis = StreamTiers.tendStepVis(StreamTiers.PLAIN);
        } else {
            return;   // not a sapling (a young tree included): the magnet alone runs
        }
        STATES.put(player.getUUID(), s);
    }

    static void onTick(LivingEntityUseItemEvent.Tick event) {
        if (STATES.isEmpty() || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        State s = STATES.get(player.getUUID());
        if (s == null) {
            return;
        }
        ServerLevel level = player.serverLevel();
        if (!StreamGate.isStreamAxe(event.getItem())) {
            stop(player, "axe gone");
            return;
        }
        if (!targetHolds(level, s)) {
            stop(player, "target gone");
            return;
        }
        if (!aimHolds(player, s)) {
            stop(player, "aim off the tree");
            return;
        }
        switch (s.phase) {
            case PAUSE -> {
                if (--s.pauseLeft <= 0) {
                    if (s.resume) {
                        s.resume = false;
                        s.pulses = 0;
                        s.phase = Phase.PULSING;   // the same ring, already paid
                    } else {
                        s.phase = Phase.START;
                    }
                }
            }
            case START -> startStep(level, player, s);
            case PULSING -> pulse(level, s, player);
        }
    }

    static void onStop(LivingEntityUseItemEvent.Stop event) {
        end(event.getEntity());
    }

    static void onFinish(LivingEntityUseItemEvent.Finish event) {
        end(event.getEntity());
    }

    static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        end(event.getEntity());
    }

    static void onDeath(LivingDeathEvent event) {
        end(event.getEntity());
    }

    static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        end(event.getEntity());
    }

    static void onServerStopped(ServerStoppedEvent event) {
        STATES.clear();
    }

    private static void end(net.minecraft.world.entity.LivingEntity entity) {
        if (!STATES.isEmpty() && entity instanceof Player p) {
            STATES.remove(p.getUUID());
        }
    }

    // ---- the pour ----------------------------------------------------------------------------------------------------

    /** The sapling or the tree is still the one fixed at the start. */
    private static boolean targetHolds(ServerLevel level, State s) {
        if (s.species != null) {
            return s.step == 0 ? DtTend.saplingSpecies(level.getBlockState(s.pos)).map(s.species::equals).orElse(false)
                    : DtTend.isTreeOf(level, s.pos, s.species);
        }
        return level.getBlockState(s.pos).getBlock() == s.block;
    }

    /** The aimed block is within 1 block horizontally of the trunk column, from the soil to 12 above; else more than 10 ticks off ends the pour. */
    private static boolean aimHolds(ServerPlayer player, State s) {
        boolean on = false;
        HitResult hit = dev.movingcastle.castlelib.rig.RigEye.pick(player, player.blockInteractionRange());
        if (hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos p = b.getBlockPos();
            on = Math.abs(p.getX() - s.pos.getX()) <= StreamTuning.AIM_HORIZONTAL
                    && Math.abs(p.getZ() - s.pos.getZ()) <= StreamTuning.AIM_HORIZONTAL
                    && p.getY() >= s.pos.getY() - StreamTuning.AIM_DOWN && p.getY() <= s.pos.getY() + StreamTuning.AIM_UP;
        }
        s.offTicks = on ? 0 : s.offTicks + 1;
        return s.offTicks <= StreamTuning.AIM_LOSS_TICKS;
    }

    private static void startStep(ServerLevel level, ServerPlayer player, State s) {
        if (s.species == null) {
            // vanilla: each advanceTree is one paid step, the first only changes the stage; two end it
            if (!StreamVis.payAll(level, s.pos, s.stepVis, player)) {
                fizzle(level, s.pos);
                stop(player, "payment refused");
                return;
            }
            BlockState state = level.getBlockState(s.pos);
            ((SaplingBlock) s.block).advanceTree(level, s.pos, state, level.random);
            s.step++;
            puff(level, s.pos);
            if (s.step >= 2) {
                stop(player, "vanilla sapling grown");
            } else {
                pause(s);
            }
            return;
        }
        if (s.step == 0 && !level.isEmptyBlock(s.pos.above())) {
            stop(player, "no room above the sapling");   // would not transition: end before anything is charged
            return;
        }
        if (!StreamVis.canPay(level, s.pos, s.stepVis, player)) {
            fizzle(level, s.pos);
            stop(player, "payment refused");
            return;
        }
        if (s.step == 0) {
            // transition first, then charge in the same tick: a refused transition costs nothing (triage row 2)
            if (!DtTend.transition(level, s.pos, s.species)) {
                stop(player, "transition refused");
                return;
            }
            StreamVis.payAll(level, s.pos, s.stepVis, player);
            s.step = 1;
            pause(s);
            return;
        }
        StreamVis.payAll(level, s.pos, s.stepVis, player);   // a ring step is paid before its first pulse (canPay checked above)
        s.startRadius = DtTend.radius(level, s.pos);
        s.bursts = 0;
        s.pulses = 0;
        s.phase = Phase.PULSING;
        pulse(level, s, player);
    }

    private static void pulse(ServerLevel level, State s, ServerPlayer player) {
        DtTend.pulse(level, s.pos);
        s.pulses++;
        int radius = DtTend.radius(level, s.pos);
        if (radius > s.startRadius) {
            s.step++;
            if (radius >= StreamTuning.END_RADIUS) {
                stop(player, "base radius " + radius);
            } else {
                pause(s);
            }
        } else if (s.pulses >= StreamTuning.MAX_PULSES) {
            // a burst ended without the ring: pause and burst again for the same ring, no new charge
            if (++s.bursts >= StreamTuning.MAX_BURSTS) {
                stop(player, StreamTuning.MAX_BURSTS + " bursts changed nothing");
            } else {
                extraBursts++;
                s.resume = true;
                pause(s);
            }
        }
    }

    private static volatile int extraBursts;

    /** Tests: bursts beyond the first, counted over every pour since start-up. */
    public static int extraBursts() {
        return extraBursts;
    }

    private static volatile String lastEnd = "";

    /** Ends the pour of one player and remembers why (tests, logs). */
    private static void stop(ServerPlayer player, String why) {
        STATES.remove(player.getUUID());
        lastEnd = why;
    }

    /** Tests: why the last pour ended on its own. */
    public static String lastEnd() {
        return lastEnd;
    }

    private static void pause(State s) {
        s.phase = Phase.PAUSE;
        s.pauseLeft = StreamTuning.PAUSE_TICKS;
    }

    private static void fizzle(ServerLevel level, BlockPos site) {
        // LOOK: placeholder, chief owns the look
        level.playSound(null, site, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.6F, 1.0F);
        level.sendParticles(new BubbleParticleOptions(0x9FB8C8, 0.8F, 0.4F, 20, 0.02F, false),
                site.getX() + 0.5, site.getY() + 0.3, site.getZ() + 0.5, 8, 0.25, 0.15, 0.25, 0.02);
    }

    private static void puff(ServerLevel level, BlockPos site) {
        // LOOK: placeholder, chief owns the look
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, site.getX() + 0.5, site.getY() + 0.5, site.getZ() + 0.5, 10, 0.3, 0.3, 0.3, 0.0);
    }
}
