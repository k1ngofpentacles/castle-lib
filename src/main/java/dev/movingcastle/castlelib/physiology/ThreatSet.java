package dev.movingcastle.castlelib.physiology;

import static dev.movingcastle.castlelib.physiology.PhysiologyTuning.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The per-player threat set of §5.2 rule 9 (part 2b): event-fed, at most {@link PhysiologyTuning#THREAT_SET_MAX} threats
 * (the least recently refreshed dropped); a threat leaves on death, unload, retarget away, distance past the threat range,
 * or {@link PhysiologyTuning#THREAT_STALE_TICKS} unrefreshed. Only threat events refresh an entry: the read never does,
 * so a silent hold keeps nothing alive. While a fight is on, one 2 Hz read per player of each threat's target and
 * distance. The tick listener is registered only while some player has a fight on (a count, not a scan): an idle server
 * carries no listener. Server thread only; nothing here is saved.
 */
public final class ThreatSet {
    /** One tracked threat and the server tick it was last refreshed by a threat event. */
    static final class Entry {
        final LivingEntity entity;
        long refreshed;

        Entry(LivingEntity entity, long refreshed) {
            this.entity = entity;
            this.refreshed = refreshed;
        }
    }

    /**
     * One player's fight: its threats and the adrenaline level of the fight's first onset (NaN before it). Since part 2b2
     * the onset is only the marker that later surges are re-spikes (the rolling cap counts those); it no longer caps them.
     */
    static final class Fight {
        ServerPlayer player;
        final List<Entry> threats = new ArrayList<>(THREAT_SET_MAX);
        double onset = Double.NaN;

        Fight(ServerPlayer player) {
            this.player = player;
        }
    }

    private static final Map<UUID, Fight> FIGHTS = new HashMap<>();
    private static ThreatSet instance;
    private static long lastRead = Long.MIN_VALUE;

    private ThreatSet() {
    }

    /**
     * The player's current fight, or a fresh one when none is on ({@code fightOn} false: the body's fight flag lapsed).
     * Registers the read listener.
     */
    static Fight fight(ServerPlayer player, boolean fightOn) {
        Fight f = FIGHTS.get(player.getUUID());
        if (f == null || !fightOn) {
            f = new Fight(player);
            FIGHTS.put(player.getUUID(), f);
        }
        f.player = player;
        if (instance == null) {
            instance = new ThreatSet();
            NeoForge.EVENT_BUS.register(instance);
        }
        return f;
    }

    /** The player's fight, or null (no fight on, or it ended at the last read). */
    static Fight existing(UUID id) {
        return FIGHTS.get(id);
    }

    /** Adds or refreshes {@code threat}; a ninth drops the least recently refreshed. */
    static void track(Fight f, LivingEntity threat, long now) {
        for (Entry e : f.threats) {
            if (e.entity == threat) {
                e.refreshed = now;
                return;
            }
        }
        if (f.threats.size() >= THREAT_SET_MAX) {
            Entry oldest = f.threats.get(0);
            for (Entry e : f.threats) {
                if (e.refreshed < oldest.refreshed) {
                    oldest = e;
                }
            }
            f.threats.remove(oldest);
        }
        f.threats.add(new Entry(threat, now));
    }

    /** Whether the player's set holds {@code threat}. */
    static boolean holds(UUID player, LivingEntity threat) {
        Fight f = FIGHTS.get(player);
        return f != null && contains(f, threat);
    }

    /** Whether the fight's set holds {@code threat} (§5.2a surprise (b): read before the event tracks it). */
    static boolean contains(Fight f, LivingEntity threat) {
        for (Entry e : f.threats) {
            if (e.entity == threat) {
                return true;
            }
        }
        return false;
    }

    /** Retarget away (the target event): drops {@code threat} from the player's set. */
    static void drop(UUID player, LivingEntity threat) {
        Fight f = FIGHTS.get(player);
        if (f != null) {
            f.threats.removeIf(e -> e.entity == threat);
        }
    }

    /** Logout: the fight goes with the player. */
    static void forget(UUID player) {
        if (FIGHTS.remove(player) != null && FIGHTS.isEmpty()) {
            stop();
        }
    }

    /** Server stop. */
    static void clear() {
        FIGHTS.clear();
        stop();
    }

    private static void stop() {
        if (instance != null) {
            NeoForge.EVENT_BUS.unregister(instance);
            instance = null;
        }
    }

    /** Players with a fight on (tests and the bench: 0 when idle). */
    public static int count() {
        return FIGHTS.size();
    }

    /** Whether the read listener is registered (false when idle). */
    public static boolean listening() {
        return instance != null;
    }

    /** Threats tracked for the player (tests). */
    public static int size(UUID player) {
        Fight f = FIGHTS.get(player);
        return f == null ? 0 : f.threats.size();
    }

    /** Whether the player has a fight in the set (tests). */
    public static boolean inFight(UUID player) {
        return FIGHTS.containsKey(player);
    }

    /** The threat's own target: the mob's target, or a brain mob's attack target memory; null for other entities. */
    static LivingEntity targetOf(LivingEntity e) {
        if (!(e instanceof Mob mob)) {
            return null;
        }
        LivingEntity t = mob.getTarget();
        if (t == null && mob.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)) {
            t = mob.getBrain().getMemory(MemoryModuleType.ATTACK_TARGET).orElse(null);
        }
        return t;
    }

    /**
     * The 2 Hz read of one player's threats (no raycast, no scan): drops the dead, unloaded, retargeted, far and stale.
     * Returns the threats left.
     */
    static int read(Fight f, long now) {
        ServerPlayer p = f.player;
        double range = THREAT_RANGE * THREAT_RANGE;
        Iterator<Entry> it = f.threats.iterator();
        while (it.hasNext()) {
            Entry e = it.next();
            LivingEntity t = e.entity;
            if (t.isRemoved() || !t.isAlive() || t.level() != p.level() || now - e.refreshed > THREAT_STALE_TICKS
                    || t.distanceToSqr(p) > range) {
                it.remove();
                continue;
            }
            if (t instanceof Mob && targetOf(t) != p) {
                it.remove();
            }
        }
        return f.threats.size();
    }

    /** One read for the player now (tests and the bench); -1 when the player has no fight. */
    public static int readNow(ServerPlayer player) {
        Fight f = FIGHTS.get(player.getUUID());
        return f == null ? -1 : read(f, Body.realNow(player));
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();
        if (lastRead != Long.MIN_VALUE && now - lastRead < THREAT_READ_TICKS && now >= lastRead) {
            return;
        }
        lastRead = now;
        Iterator<Map.Entry<UUID, Fight>> it = FIGHTS.entrySet().iterator();
        while (it.hasNext()) {
            Fight f = it.next().getValue();
            ServerPlayer p = f.player;
            if (p.isRemoved()) {
                ServerPlayer again = server.getPlayerList().getPlayer(p.getUUID());
                if (again == null) {
                    it.remove();
                    continue;
                }
                f.player = again;
                p = again;
            }
            if (!Physiology.applies(p) || p.getData(Body.BODY).combatUntil <= now) {
                it.remove();   // the fight ended 20 s after its last threat event
                continue;
            }
            read(f, now);
        }
        if (FIGHTS.isEmpty()) {
            stop();
        }
    }
}
