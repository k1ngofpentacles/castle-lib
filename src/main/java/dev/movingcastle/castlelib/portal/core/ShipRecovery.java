package dev.movingcastle.castlelib.portal.core;

import dev.movingcastle.castlelib.portal.PortalBootstrap;
import dev.movingcastle.castlelib.portal.PortalIds;
import dev.movingcastle.castlelib.portal.util.AabbUtil;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.HoldingSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

public final class ShipRecovery {
    /** Ticks Sable gets to load the ship once every chunk it needs has loaded. */
    private static final long WAIT_TICKS = 200L;
    /**
     * castle-lib C1p3: the woken chunks load asynchronously, so give up only when both this many ticks and
     * {@link #CHUNK_LOAD_CAP_MILLIS} of real time have passed without them loading (the same 60 s at 20 ticks a second;
     * a server ticking faster, like the GameTest server, still waits for the disk).
     */
    private static final long CHUNK_LOAD_CAP_TICKS = 1200L;
    private static final long CHUNK_LOAD_CAP_MILLIS = 60_000L;
    private static final int WAKE_CHUNK_RADIUS = 4;
    /** A region ticket of radius r keeps chunks up to r - 2 from its centre entity-ticking. */
    private static final int ENTITY_TICKING_MARGIN = 2;

    private static final List<Pending> pending = Collections.synchronizedList(new ArrayList<>());

    private static final class Pending {
        final UUID uuid;
        final ServerLevel level;
        final Vec3 wakePos;
        final Vec3 target;
        /** The chunk the ship is filed under (its holding chunk or its saved pointer's chunk). */
        final ChunkPos storedChunk;
        final long capTick;
        final long capNanos;
        final Consumer<Component> feedback;
        /** Set when every chunk Sable needs is first seen loaded; -1 until then. */
        long deadlineTick = -1L;
        int wakeRadius = WAKE_CHUNK_RADIUS;

        Pending(UUID uuid, ServerLevel level, Vec3 wakePos, ChunkPos storedChunk, Vec3 target, long capTick,
                Consumer<Component> feedback) {
            this.uuid = uuid;
            this.level = level;
            this.wakePos = wakePos;
            this.storedChunk = storedChunk;
            this.target = target;
            this.capTick = capTick;
            this.capNanos = System.nanoTime() + CHUNK_LOAD_CAP_MILLIS * 1_000_000L;
            this.feedback = feedback;
        }
    }

    private ShipRecovery() {}

    /** castle-lib C1p3: drop pending recoveries of a level that unloads (a stale level must never be ticked). */
    public static void forget(ServerLevel level) {
        pending.removeIf(p -> p.level == level);
    }

    public static boolean start(ServerLevel level, UUID uuid, Vec3 target, Consumer<Component> feedback) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return false;

        ServerSubLevel loaded = (ServerSubLevel) container.getSubLevel(uuid);
        if (loaded != null && !loaded.isRemoved()) {
            bring(level, container, loaded, target);
            feedback.accept(Component.literal("Airship " + uuid + " brought to " + format(target))
                    .withStyle(ChatFormatting.GREEN));
            return true;
        }

        ShipDirectory.Entry entry = ShipDirectory.find(level, uuid);
        if (entry == null) return false;

        PortalTeleport.holdDestinationChunks(level, entry.position(), WAKE_CHUNK_RADIUS);
        level.getChunk(entry.chunk().x, entry.chunk().z);
        pending.add(new Pending(uuid, level, entry.position(), entry.chunk(), target,
                level.getServer().getTickCount() + CHUNK_LOAD_CAP_TICKS, feedback));
        feedback.accept(Component.literal("Waking airship " + uuid + " where it was stored at "
                + format(entry.position()) + "; it will be brought to you once it loads")
                .withStyle(ChatFormatting.AQUA));
        PortalBootstrap.LOGGER.info("[CastleLib/portals] recovery requested for airship {} stored at {} in {}",
                uuid, entry.position(), level.dimension().location());
        return true;
    }

    public static void tick(MinecraftServer server) {
        if (pending.isEmpty()) return;
        long now = server.getTickCount();
        synchronized (pending) {
            Iterator<Pending> it = pending.iterator();
            while (it.hasNext()) {
                Pending p = it.next();
                ServerSubLevelContainer container = SubLevelContainer.getContainer(p.level);
                if (container == null) {
                    it.remove();
                    continue;
                }
                ServerSubLevel sub = (ServerSubLevel) container.getSubLevel(p.uuid);
                if (sub != null && !sub.isRemoved()) {
                    bring(p.level, container, sub, p.target);
                    p.feedback.accept(Component.literal("Airship " + p.uuid + " recovered to " + format(p.target))
                            .withStyle(ChatFormatting.GREEN));
                    PortalBootstrap.LOGGER.info("[CastleLib/portals] recovered airship {} to {} in {}",
                            p.uuid, p.target, p.level.dimension().location());
                    it.remove();
                    continue;
                }
                if (p.deadlineTick < 0L && neededChunksLoaded(p, container)) {
                    p.deadlineTick = now + WAIT_TICKS;
                }
                boolean expired = p.deadlineTick >= 0L
                        ? now >= p.deadlineTick
                        : now >= p.capTick && System.nanoTime() - p.capNanos >= 0L;
                if (expired) {
                    p.feedback.accept(Component.literal("Airship " + p.uuid + " did not load; its stored data is at "
                            + format(p.wakePos) + ". Check the server log for why it would not load.")
                            .withStyle(ChatFormatting.RED));
                    PortalBootstrap.LOGGER.warn("[CastleLib/portals] recovery timed out for airship {} stored at {} in {}",
                            p.uuid, p.wakePos, p.level.dimension().location());
                    it.remove();
                    continue;
                }
                PortalTeleport.holdDestinationChunks(p.level, p.wakePos, p.wakeRadius);
            }
        }
    }

    /**
     * castle-lib C1p3: true once the stored chunk and every chunk Sable checks before it loads the ship are
     * entity-ticking. Sable files a held ship under the first unloaded chunk its bounds (grown by one block) meet, which
     * is often a neighbour of the centre chunk, and loads it only when that chunk is visible again and all chunks under
     * the bounds are loaded (SubLevelHoldingChunk.canLoadSubLevel). Watching the centre chunk alone started the wait too
     * early. Bounds are known while Sable holds the ship in memory; for a ship saved to disk they become known once its
     * holding chunk is read back, so this is evaluated every tick. Also widens the wake ticket to cover the chunks.
     */
    private static boolean neededChunksLoaded(Pending p, ServerSubLevelContainer container) {
        ChunkPos wake = new ChunkPos(BlockPos.containing(p.wakePos));
        int minX = p.storedChunk.x, maxX = p.storedChunk.x, minZ = p.storedChunk.z, maxZ = p.storedChunk.z;
        HoldingSubLevel held = container.getHoldingChunkMap().getHoldingSubLevel(p.uuid);
        if (held != null && held.data() != null) {
            BoundingBox3dc b = held.data().bounds();
            minX = Math.min(minX, Mth.floor(b.minX() - 1.0) >> 4);
            maxX = Math.max(maxX, Mth.floor(b.maxX() + 1.0) >> 4);
            minZ = Math.min(minZ, Mth.floor(b.minZ() - 1.0) >> 4);
            maxZ = Math.max(maxZ, Mth.floor(b.maxZ() + 1.0) >> 4);
        }
        int reach = Math.max(Math.max(Math.abs(minX - wake.x), Math.abs(maxX - wake.x)),
                Math.max(Math.abs(minZ - wake.z), Math.abs(maxZ - wake.z)));
        p.wakeRadius = Math.max(p.wakeRadius, reach + ENTITY_TICKING_MARGIN);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!p.level.isPositionEntityTicking(new BlockPos(x << 4, 0, z << 4))) return false;
            }
        }
        return true;
    }

    private static void bring(ServerLevel level, ServerSubLevelContainer container, ServerSubLevel sub, Vec3 target) {
        AABB box = AabbUtil.worldAabb(sub);
        Vec3 subPos = new Vec3(sub.logicalPose().position().x(), sub.logicalPose().position().y(),
                sub.logicalPose().position().z());
        Vec3 landing = new Vec3(target.x, target.y + (subPos.y - box.minY), target.z);
        landing = PortalTeleport.raiseLandingUntilClear(level, sub, landing);

        int radius = (int) Math.ceil((Math.max(box.getXsize(), box.getZsize()) / 2.0 + 16.0) / 16.0);
        PortalTeleport.holdDestinationChunks(level, landing, radius);

        PhysicsPipeline pipeline = container.physicsSystem().getPipeline();
        pipeline.resetVelocity(sub);
        pipeline.teleport(sub, new Vector3d(landing.x, landing.y, landing.z), sub.logicalPose().orientation());
        PortalTeleport.forceClientSync(level, sub, true);
        PortalCooldown.mark(sub.getUniqueId(), level.getServer().getTickCount());
    }

    private static String format(Vec3 pos) {
        return String.format("%.1f, %.1f, %.1f", pos.x, pos.y, pos.z);
    }
}
