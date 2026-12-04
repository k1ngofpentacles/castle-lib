package dev.movingcastle.castlelib.world.brain;

import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The one door for payloads on a world-brain channel (far-fauna council, point 9): every payload whose id is under
 * {@code castlelib:world_brain} must go out through {@link #send}, which counts it per prefix. Phase 1 has no world-brain channel
 * and sends nothing, and the tests assert exactly that (a count of 0 on these ids), never that Castle Lib sends nothing at all.
 */
public final class BrainPayloads {
    public static final String PREFIX = "castlelib:world_brain";
    private static final AtomicLong SENT = new AtomicLong();

    private BrainPayloads() {
    }

    /** Sends a world-brain payload to a player and counts it. */
    public static void send(ServerPlayer player, CustomPacketPayload payload) {
        if (payload.type().id().toString().startsWith(PREFIX)) {
            SENT.incrementAndGet();
        }
        PacketDistributor.sendToPlayer(player, payload);
    }

    /**
     * Sends a world-brain payload to every player of the level within {@code range} blocks of {@code at} (counted per player, through
     * {@link #send}). Returns how many were sent. Loops, no lambda: it runs in a work item.
     */
    public static int sendNear(net.minecraft.server.level.ServerLevel level, net.minecraft.world.phys.Vec3 at, double range, CustomPacketPayload payload) {
        int n = 0;
        double r2 = range * range;
        for (ServerPlayer p : level.players()) {
            if (p.position().distanceToSqr(at) <= r2) {
                send(p, payload);
                n++;
            }
        }
        return n;
    }

    /** Payloads sent on ids under {@link #PREFIX} since start. */
    public static long sent() {
        return SENT.get();
    }
}
