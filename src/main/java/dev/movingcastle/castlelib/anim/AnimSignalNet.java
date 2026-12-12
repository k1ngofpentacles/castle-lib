package dev.movingcastle.castlelib.anim;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.anim.AnimSignalPayloads.Entry;
import dev.movingcastle.castlelib.anim.AnimSignalPayloads.SignalPayload;
import dev.movingcastle.castlelib.combat.moveset.Movesets;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The server half of the animation signal (animation batch 0 part C; the public face is {@code api.anim.AnimSignals}).
 *
 * <p><b>Queue.</b> A signal sent during a tick waits in a per-entity list; one tick listener flushes every list as one
 * payload per entity at the end of the server tick ({@link ServerTickEvent.Post}) and unregisters itself: the listener is
 * registered only while the queue holds something (as {@code physiology.BodyClock}), so an idle server carries none.
 *
 * <p><b>Holds.</b> A signal registered {@code hold} (or sent through {@code hold}) is also kept per entity UUID with its
 * start and end tick. Nothing ticks them: an expired hold is dropped when next read (a late joiner, a new hold on the same
 * entity). They are re-sent, with their true start tick, to a player who starts tracking the entity and to the player itself
 * at login; dropped when the entity leaves the level, dies, and at server stop.
 *
 * <p>Server main thread only. Tests replace the {@link Sink}.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class AnimSignalNet {
    private static final Logger LOG = LoggerFactory.getLogger("castlelib/anim_signals");

    /** Where payloads go; the default sends through NeoForge, tests capture. */
    public interface Sink {
        /** To the entity (when it is a player) and everyone tracking it. */
        void toTrackers(Entity entity, CustomPacketPayload payload);

        void toPlayer(ServerPlayer player, CustomPacketPayload payload);

        /** To everyone tracking the entity, never the entity itself (lq-344 S3a: the {@code strike} signal). Tests that do not tell the two apart may leave the default. */
        default void toTrackersOnly(Entity entity, CustomPacketPayload payload) {
            toTrackers(entity, payload);
        }
    }

    private static final Sink NEOFORGE = new Sink() {
        @Override
        public void toTrackersOnly(Entity entity, CustomPacketPayload payload) {
            PacketDistributor.sendToPlayersTrackingEntity(entity, payload);
        }

        @Override
        public void toTrackers(Entity entity, CustomPacketPayload payload) {
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, payload);
        }

        @Override
        public void toPlayer(ServerPlayer player, CustomPacketPayload payload) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    };

    private static volatile Sink sink = NEOFORGE;

    private record Hold(int index, long start, long end, int arg) {
    }

    private static final IdentityHashMap<Entity, List<Entry>> QUEUE = new IdentityHashMap<>();
    private static final Map<UUID, List<Hold>> HOLDS = new HashMap<>();
    private static final Set<ResourceLocation> WARNED = new HashSet<>();
    private static Flusher flusher;
    private static boolean warnedClientSide;

    private AnimSignalNet() {
    }

    /** Replaces the sink (tests); {@code null} restores the NeoForge one. */
    public static void setSink(Sink s) {
        sink = s == null ? NEOFORGE : s;
    }

    // ---- sending ----

    /** Queues one signal; false when refused (a client entity, an unknown id). */
    public static boolean send(Entity entity, ResourceLocation id, int durationTicks, int arg, boolean forceHold) {
        if (entity == null || entity.level().isClientSide()) {
            if (!warnedClientSide) {
                warnedClientSide = true;
                LOG.warn("Castle Lib: AnimSignals is server side: a call for a client-side entity was ignored");
            }
            return false;
        }
        int index = AnimSignalRegistry.index(id);
        if (index < 0) {
            if (WARNED.add(id)) LOG.warn("Castle Lib: anim signal {} is not registered; send ignored", id);
            return false;
        }
        AnimSignalDef def = AnimSignalRegistry.def(index);
        int duration = Mth.clamp(durationTicks, 1, def.maxTicks());
        int a = arg & 0xFF;
        long start = entity.level().getGameTime();
        enqueue(entity, new Entry(index, start, duration, a));
        if (def.hold() || forceHold) {
            keep(entity, new Hold(index, start, start + duration, a));
        }
        return true;
    }

    /**
     * Like {@link #send} (never a hold), but a signal of the same id already queued for this entity this tick is replaced, so an
     * entity sends at most one entry of it per tick (lq-377: a second knockback, three multishot projectiles).
     */
    public static boolean sendReplacing(Entity entity, ResourceLocation id, int durationTicks, int arg) {
        if (entity == null || entity.level().isClientSide()) {
            return false;
        }
        int index = AnimSignalRegistry.index(id);
        if (index < 0) {
            if (WARNED.add(id)) LOG.warn("Castle Lib: anim signal {} is not registered; send ignored", id);
            return false;
        }
        int duration = Mth.clamp(durationTicks, 1, AnimSignalRegistry.def(index).maxTicks());
        List<Entry> queued = QUEUE.get(entity);
        if (queued != null) {
            queued.removeIf(e -> e.index() == index);
        }
        enqueue(entity, new Entry(index, entity.level().getGameTime(), duration, arg & 0xFF));
        return true;
    }

    /**
     * Sends one signal at once, to the entity's trackers only (never the entity: lq-344 S3a, the attacker's own client starts
     * its own clip). Not queued and not held: one payload with one entry. False when refused (a client entity, an unknown id).
     */
    public static boolean sendToTrackers(Entity entity, ResourceLocation id, int durationTicks, int arg) {
        if (entity == null || entity.level().isClientSide()) {
            return false;
        }
        int index = AnimSignalRegistry.index(id);
        if (index < 0) {
            if (WARNED.add(id)) LOG.warn("Castle Lib: anim signal {} is not registered; send ignored", id);
            return false;
        }
        int duration = Mth.clamp(durationTicks, 1, AnimSignalRegistry.def(index).maxTicks());
        sink.toTrackersOnly(entity, new SignalPayload(entity.getId(), List.of(new Entry(index, entity.level().getGameTime(), duration, arg & 0xFF))));
        return true;
    }

    /**
     * Cuts a signal's clip at once: one entry of duration 0 with {@code arg} (the argument the clip was started with, so the
     * binding resolves the same clip), to the entity's trackers and the entity itself (lq-344 S3c: a cancelled strike). The client
     * stops the clip the row names ({@code AnimSignalClient.deliver}, duration 0). False when refused (a client entity, an unknown id).
     */
    public static boolean cancel(Entity entity, ResourceLocation id, int arg) {
        if (entity == null || entity.level().isClientSide()) {
            return false;
        }
        int index = AnimSignalRegistry.index(id);
        if (index < 0) {
            if (WARNED.add(id)) LOG.warn("Castle Lib: anim signal {} is not registered; cancel ignored", id);
            return false;
        }
        sink.toTrackers(entity, new SignalPayload(entity.getId(), List.of(new Entry(index, entity.level().getGameTime(), 0, arg & 0xFF))));
        return true;
    }

    /**
     * As {@link #cancel} but to the entity's trackers only, never the entity itself (the backstep's yield: the owner stopped the clip on its own client and must not see a signal
     * for it). One entry of duration 0 with {@code arg}. False when refused (a client entity, an unknown id).
     */
    public static boolean cancelToTrackers(Entity entity, ResourceLocation id, int arg) {
        if (entity == null || entity.level().isClientSide()) {
            return false;
        }
        int index = AnimSignalRegistry.index(id);
        if (index < 0) {
            if (WARNED.add(id)) LOG.warn("Castle Lib: anim signal {} is not registered; cancel ignored", id);
            return false;
        }
        sink.toTrackersOnly(entity, new SignalPayload(entity.getId(), List.of(new Entry(index, entity.level().getGameTime(), 0, arg & 0xFF))));
        return true;
    }

    /** One payload to one player (the strike refusal). */
    public static void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        sink.toPlayer(player, payload);
    }

    /** Ends a hold: forgets it and tells watchers (an entry of duration 0). Returns false when nothing was held. */
    public static boolean release(Entity entity, ResourceLocation id) {
        if (entity == null || entity.level().isClientSide()) {
            return false;
        }
        int index = AnimSignalRegistry.index(id);
        if (index < 0) {
            return false;
        }
        List<Hold> list = HOLDS.get(entity.getUUID());
        boolean had = false;
        if (list != null) {
            had = list.removeIf(h -> h.index() == index);
            if (list.isEmpty()) HOLDS.remove(entity.getUUID());
        }
        enqueue(entity, new Entry(index, entity.level().getGameTime(), 0, 0));
        return had;
    }

    private static void enqueue(Entity entity, Entry entry) {
        QUEUE.computeIfAbsent(entity, k -> new ArrayList<>(2)).add(entry);
        if (flusher == null) {
            flusher = new Flusher();
            NeoForge.EVENT_BUS.register(flusher);
        }
    }

    private static void keep(Entity entity, Hold hold) {
        List<Hold> list = HOLDS.computeIfAbsent(entity.getUUID(), k -> new ArrayList<>(2));
        list.removeIf(h -> h.index() == hold.index() || h.end() <= hold.start());
        list.add(hold);
    }

    /** Sends and clears the queue, and unregisters the tick listener. */
    public static void flush() {
        List<Map.Entry<Entity, List<Entry>>> out = new ArrayList<>(QUEUE.entrySet());
        QUEUE.clear();
        stopFlusher();
        for (Map.Entry<Entity, List<Entry>> e : out) {
            Entity entity = e.getKey();
            if (entity.isRemoved()) continue;
            sink.toTrackers(entity, new SignalPayload(entity.getId(), List.copyOf(e.getValue())));
        }
    }

    private static void stopFlusher() {
        if (flusher != null) {
            NeoForge.EVENT_BUS.unregister(flusher);
            flusher = null;
        }
    }

    /** The tick listener, an instance so it can be registered and unregistered while work waits. */
    public static final class Flusher {
        @SubscribeEvent
        public void onTick(ServerTickEvent.Post event) {
            flush();
        }
    }

    // ---- state for tests ----

    /** Whether the flush listener is registered (tests: false when idle). */
    public static boolean listening() {
        return flusher != null;
    }

    /** Entities with signals waiting. */
    public static int queued() {
        return QUEUE.size();
    }

    /** Entities with a recorded hold. */
    public static int holdCount() {
        return HOLDS.size();
    }

    /** Clears the queue, the holds and the listener (server stop, tests). */
    public static void clear() {
        QUEUE.clear();
        HOLDS.clear();
        stopFlusher();
    }

    // ---- holds: late joiners ----

    /** Re-sends the entity's live holds to one player, with their true start ticks; expired ones are dropped here. */
    static void resend(ServerPlayer to, Entity entity) {
        List<Hold> list = HOLDS.get(entity.getUUID());
        if (list == null) return;
        long now = entity.level().getGameTime();
        list.removeIf(h -> h.end() <= now);
        if (list.isEmpty()) {
            HOLDS.remove(entity.getUUID());
            return;
        }
        List<Entry> entries = new ArrayList<>(list.size());
        for (Hold h : list) entries.add(new Entry(h.index(), h.start(), (int) (h.end() - h.start()), h.arg()));
        sink.toPlayer(to, new SignalPayload(entity.getId(), entries));
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (HOLDS.isEmpty() || !(event.getEntity() instanceof ServerPlayer player)) return;
        resend(player, event.getTarget());
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (HOLDS.isEmpty() || !(event.getEntity() instanceof ServerPlayer player)) return;
        resend(player, player);
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (HOLDS.isEmpty() || event.getLevel().isClientSide()) return;
        HOLDS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (HOLDS.isEmpty()) return;
        HOLDS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        clear();
    }

    // ---- login and /reload: the table and the moveset kinds ----

    /** The table payload for the current registry. */
    public static AnimSignalPayloads.TablePayload tablePayload() {
        return new AnimSignalPayloads.TablePayload(AnimSignalRegistry.table().defs());
    }

    /** The kinds payload for the current movesets. */
    public static AnimSignalPayloads.KindsPayload kindsPayload() {
        Movesets.KindTable t = Movesets.kindTable();
        return new AnimSignalPayloads.KindsPayload(t.kinds(), t.items(), t.kindIndex());
    }

    /** The strike table payload for the current movesets (lq-344 S2). */
    public static AnimSignalPayloads.StrikePayload strikePayload() {
        return new AnimSignalPayloads.StrikePayload(dev.movingcastle.castlelib.combat.strike.StrikeTable.current().rows(),
                dev.movingcastle.castlelib.combat.strike.StrikeConfig.playersOn()); // lq-344 S3b: the mode rides the table
    }

    @SubscribeEvent
    public static void onDatapackSync(OnDatapackSyncEvent event) {
        var table = tablePayload();
        var kinds = kindsPayload();
        var strike = strikePayload();
        event.getRelevantPlayers().forEach(p -> {
            sink.toPlayer(p, table);
            sink.toPlayer(p, kinds);
            sink.toPlayer(p, strike);
        });
    }
}
