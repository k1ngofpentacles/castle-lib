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

    /** Payloads sent on ids under {@link #PREFIX} since start. */
    public static long sent() {
        return SENT.get();
    }
}
