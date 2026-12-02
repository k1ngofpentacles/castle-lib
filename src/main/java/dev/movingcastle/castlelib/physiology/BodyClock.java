package dev.movingcastle.castlelib.physiology;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The due queue (§3.4, mechanical): one due tick per player for the next thing that changes on its own (the crash start,
 * its end, the fight's end, a band crossing), so the client hears of it on time. The tick listener is registered only while
 * the queue holds a player, polls once a second, and unregisters itself when the queue empties: an idle server carries no
 * listener.
 */
public final class BodyClock {
    private record Due(ServerPlayer player, long at) {
    }

    private static final Map<UUID, Due> DUE = new HashMap<>();
    private static BodyClock instance;
    private static long lastPoll = Long.MIN_VALUE;

    private BodyClock() {
    }

    /** Sets (or with {@code at < 0} clears) the player's due tick. */
    static void schedule(ServerPlayer player, long at) {
        if (at < 0) {
            if (DUE.remove(player.getUUID()) != null && DUE.isEmpty()) {
                stop();
            }
            return;
        }
        DUE.put(player.getUUID(), new Due(player, at));
        if (instance == null) {
            instance = new BodyClock();
            NeoForge.EVENT_BUS.register(instance);
        }
    }

    static void drop(UUID id) {
        if (DUE.remove(id) != null && DUE.isEmpty()) {
            stop();
        }
    }

    /** Clears everything (server stop). */
    static void clear() {
        DUE.clear();
        stop();
    }

    private static void stop() {
        if (instance != null) {
            NeoForge.EVENT_BUS.unregister(instance);
            instance = null;
        }
    }

    /** Players in the queue (tests: 0 when idle). */
    public static int size() {
        return DUE.size();
    }

    /** Whether the tick listener is registered (tests: false when idle). */
    public static boolean listening() {
        return instance != null;
    }

    /** The due tick of a player, or -1 (tests). */
    public static long dueOf(UUID id) {
        Due d = DUE.get(id);
        return d == null ? -1 : d.at();
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();
        if (lastPoll != Long.MIN_VALUE && now - lastPoll < PhysiologyTuning.POLL_TICKS && now >= lastPoll) {
            return;
        }
        lastPoll = now;
        List<Due> ready = new ArrayList<>();
        for (Due d : DUE.values()) {
            if (d.at() <= now) {
                ready.add(d);
            }
        }
        for (Due d : ready) {
            ServerPlayer p = d.player();
            if (p.isRemoved()) {
                p = server.getPlayerList().getPlayer(p.getUUID());
            }
            if (p == null) {
                DUE.remove(d.player().getUUID());
                continue;
            }
            DUE.remove(p.getUUID());
            Physiology.afterWrite(p);
        }
        if (DUE.isEmpty()) {
            stop();
        }
    }
}
