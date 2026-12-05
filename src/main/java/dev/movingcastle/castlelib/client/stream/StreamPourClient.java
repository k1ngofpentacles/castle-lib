package dev.movingcastle.castlelib.client.stream;

import com.leclowndu93150.thaumaturge.content.particle.BubbleParticleOptions;
import dev.movingcastle.castlelib.compat.stream.StreamGate;
import dev.movingcastle.castlelib.compat.stream.tend.StreamTuning;
import dev.movingcastle.castlelib.compat.stream.tend.dt.DtTend;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;

/**
 * The placeholder pour (client only): while the local player holds use with the axe, started on a sapling, and aims at that
 * sapling or at a Dynamic Trees tree whose base radius is under 8, two of Thaumaturge's bubble particles a tick run from in front
 * of the player toward the aimed block. No payload: it reads only what the client has (the aim and the block states). Idle cost:
 * the handlers return at once unless the local player uses the axe. The pour starts only when the hold started on a sapling,
 * because the server tends only a sapling fixed at the start; a young tree aimed at later is shown only for that hold.
 */
public final class StreamPourClient {
    private static boolean registered;
    private static boolean startedOnSapling;

    private StreamPourClient() {
    }

    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;
        NeoForge.EVENT_BUS.addListener(StreamPourClient::onStart);
        NeoForge.EVENT_BUS.addListener(StreamPourClient::onTick);
    }

    private static boolean local(net.minecraft.world.entity.LivingEntity e) {
        return e.level().isClientSide() && e == Minecraft.getInstance().player && StreamGate.isStreamAxe(e.getUseItem().isEmpty() ? e.getMainHandItem() : e.getUseItem());
    }

    private static void onStart(LivingEntityUseItemEvent.Start event) {
        if (!event.getEntity().level().isClientSide() || event.getEntity() != Minecraft.getInstance().player
                || !StreamGate.isStreamAxe(event.getItem())) {
            return;
        }
        Level level = event.getEntity().level();
        BlockHitResult hit = aim((LocalPlayer) event.getEntity());
        startedOnSapling = hit != null && isSapling(level.getBlockState(hit.getBlockPos()));
    }

    private static void onTick(LivingEntityUseItemEvent.Tick event) {
        if (!startedOnSapling || !(event.getEntity() instanceof LocalPlayer player) || !local(player)) {
            return;
        }
        BlockHitResult hit = aim(player);
        if (hit == null) {
            return;
        }
        Level level = player.level();
        BlockPos pos = hit.getBlockPos();
        if (!isSapling(level.getBlockState(pos)) && !youngTree(level, pos)) {
            return;
        }
        // LOOK: placeholder, chief owns the look
        RandomSource rand = level.getRandom();
        Vec3 from = dev.movingcastle.castlelib.rig.RigEye.eyePosition(player, 1.0F).add(player.getLookAngle().scale(0.8)).add(0.0, -0.35, 0.0);
        Vec3 to = Vec3.atCenterOf(pos);
        for (int i = 0; i < StreamTuning.CLIENT_PARTICLES_PER_TICK; i++) {
            Vec3 start = from.add(rand.triangle(0.0, 0.15), rand.triangle(0.0, 0.1), rand.triangle(0.0, 0.15));
            Vec3 v = to.subtract(start).scale(0.12);
            level.addParticle(new BubbleParticleOptions(0x5555FF, 1.0F, 0.3F + rand.nextFloat() * 0.2F, 8, 0.0F, false),
                    start.x, start.y, start.z, v.x, v.y, v.z);
        }
    }

    private static BlockHitResult aim(LocalPlayer player) {
        HitResult hit = dev.movingcastle.castlelib.rig.RigEye.pick(player, player.blockInteractionRange());
        return hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK ? b : null;
    }

    private static boolean isSapling(BlockState state) {
        return (StreamGate.dtLoaded() && DtTend.isSapling(state)) || (state.is(BlockTags.SAPLINGS) && state.getBlock() instanceof SaplingBlock);
    }

    /** A DT tree whose base trunk radius is under 8. */
    private static boolean youngTree(Level level, BlockPos pos) {
        if (!StreamGate.dtLoaded()) {
            return false;
        }
        BlockPos base = DtTend.baseOf(level, pos);
        return base != null && DtTend.radius(level, base) < StreamTuning.END_RADIUS;
    }
}
