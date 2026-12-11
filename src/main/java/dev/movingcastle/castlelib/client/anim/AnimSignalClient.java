package dev.movingcastle.castlelib.client.anim;

import dev.movingcastle.castlelib.anim.AnimSignalDef;
import dev.movingcastle.castlelib.anim.AnimSignalMath;
import dev.movingcastle.castlelib.anim.AnimSignalPayloads;
import dev.movingcastle.castlelib.anim.AnimSignalPayloads.Entry;
import dev.movingcastle.castlelib.anim.BindingTable;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * Animation batch 0 part C, client: receives the signal table, the signals and the moveset kinds (installed as the
 * {@link AnimSignalPayloads.ClientSink} from client setup). A signal is resolved through {@link AnimBindings}; a row's clip
 * starts on the clip's own layer flagged {@code bySignal}, with the signal's {@code cancels} layers stopped first, at clip time
 * {@code max(0, elapsed - 2)} (elapsed = client game time + partial tick - the start tick; the first two ticks are never
 * skipped). No row: one DEBUG line per signal id and nothing plays. A held signal's clip is stopped when its duration ends by a
 * small client tick queue registered only while one waits. Runs on the client main thread.
 */
public final class AnimSignalClient implements AnimSignalPayloads.ClientSink {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static final AnimSignalClient INSTANCE = new AnimSignalClient();
    /** lq-344 S3h: read once; true logs the signal line at INFO (it then lands in latest.log). */
    private static final boolean SIGNAL_LOG = Boolean.getBoolean("castlelib.anim.signalLog");
    private static volatile List<AnimSignalDef> defs = List.of();
    private static final Set<ResourceLocation> NO_ROW_LOGGED = new HashSet<>();
    private static final Set<Integer> BAD_INDEX_LOGGED = new HashSet<>();

    private record Due(int entityId, ResourceLocation clip, long endTick) {
    }

    private static final List<Due> DUE = new ArrayList<>();
    private static Ender ender;
    /** lq-378: what each entity holds (read by held / not_held binding rows). Cleared on logout and level change. */
    private static final dev.movingcastle.castlelib.anim.HoldLedger HOLDS = new dev.movingcastle.castlelib.anim.HoldLedger();
    private static ClientLevel holdsLevel;

    private AnimSignalClient() {
    }

    /** lq-378: true while {@code entityId} holds the hold-signal {@code signal} on this client. */
    public static boolean holds(int entityId, ResourceLocation signal) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return false;
        if (level != holdsLevel) { // a level change drops every hold
            HOLDS.clear();
            holdsLevel = level;
            return false;
        }
        return HOLDS.holds(entityId, signal, level.getGameTime());
    }

    /** Installs the sink and the logout cleaner; called once from client setup. */
    public static void init() {
        AnimSignalPayloads.setClientSink(INSTANCE);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, e -> clear());
        dev.movingcastle.castlelib.client.combat.StrikeClient.init(); // lq-344 S3b: the attacker's own strike
        dev.movingcastle.castlelib.client.combat.PerfectBlockCue.init(); // lq-378: the ward flash off the shield
    }

    static void clear() {
        ClientStrikes.clear();
        DUE.clear();
        HOLDS.clear();
        holdsLevel = null;
        stopEnder();
        NO_ROW_LOGGED.clear();
        BAD_INDEX_LOGGED.clear();
    }

    @Override
    public void table(AnimSignalPayloads.TablePayload payload) {
        defs = payload.defs();
        NO_ROW_LOGGED.clear();
        AnimBindings.setSignals(payload.defs());
    }

    /** The server refused this player's strike click: posts {@link StrikeRefusedEvent} (S3b's clip and counter answer it). */
    @Override
    public void strikeRefused(AnimSignalPayloads.StrikeRefusedPayload payload) {
        NeoForge.EVENT_BUS.post(new StrikeRefusedEvent(payload.side()));
    }

    /** The server held off this player's item use from the strike's commit point (lq-344 S3c): drop the predicted use. */
    @Override
    public void strikeUseHeld(AnimSignalPayloads.StrikeUseHeldPayload payload) {
        dev.movingcastle.castlelib.client.combat.StrikeClient.useHeld();
    }

    @Override
    public void strikeBufferCleared(AnimSignalPayloads.StrikeBufferClearedPayload payload) {
        dev.movingcastle.castlelib.client.combat.StrikeClient.bufferCleared();
    }

    /** The server's real length of the own latest posture blow (combat slice 1c): re-time it. */
    @Override
    public void strikeLength(AnimSignalPayloads.StrikeLengthPayload payload) {
        dev.movingcastle.castlelib.client.combat.StrikeClient.retime(payload.ticks());
    }

    @Override
    public void kinds(AnimSignalPayloads.KindsPayload payload) {
        MovesetKinds.set(payload);
    }

    @Override
    public void strike(AnimSignalPayloads.StrikePayload payload) {
        ClientStrikes.set(payload);
    }

    @Override
    public void signals(AnimSignalPayloads.SignalPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        Entity e = level.getEntity(payload.entityId());
        if (!(e instanceof LivingEntity entity)) return;
        float partial = mc.getTimer().getGameTimeDeltaPartialTick(false);
        boolean firstPerson = entity == mc.player && mc.options.getCameraType().isFirstPerson();
        List<AnimSignalDef> table = defs;
        for (Entry en : payload.entries()) {
            if (en.index() < 0 || en.index() >= table.size()) {
                if (BAD_INDEX_LOGGED.add(en.index())) LOGGER.debug("[castlelib] anim signal index {} is not in the table; ignored", en.index());
                continue;
            }
            if (table.get(en.index()).hold()) { // lq-378: every hold is recorded, whether or not a row binds it
                if (level != holdsLevel) {
                    HOLDS.clear();
                    holdsLevel = level;
                }
                HOLDS.record(entity.getId(), table.get(en.index()).id(), en.start(), en.duration(), level.getGameTime());
            }
            if (table.get(en.index()).id().equals(dev.movingcastle.castlelib.anim.AnimSignalWiring.STRIKE)) {
                if (en.duration() == 0) {
                    // lq-344 S3c: a cancelled strike. Stop the clip this entity's strike started (recorded below), never re-resolve the
                    // binding: after an item switch the row would resolve against the new item. The own player cuts its latest own clip.
                    ResourceLocation cut = entity == mc.player ? dev.movingcastle.castlelib.client.combat.StrikeClient.cutOwn() : null;
                    ResourceLocation cutW = dev.movingcastle.castlelib.client.combat.StrikeClient.cutWatched(entity);
                    if (cut == null) cut = cutW;
                    if (SIGNAL_LOG || LOGGER.isDebugEnabled()) { // lq-344 S3h: the cut is logged too (it skips deliver)
                        logLine("[castlelib] anim signal {} arg {} dur 0 server entity {} clip {} cut", table.get(en.index()).id(), en.arg(),
                                entity.getId(), cut == null ? "none" : cut);
                    }
                    continue;
                }
                dev.movingcastle.castlelib.client.combat.StrikeClient.noteStrike(entity); // lq-344 S3b: the recharge restarts here
                ResourceLocation started = deliver(level, entity, table.get(en.index()), en.index(), en.arg(), en.start(), en.duration(), partial, firstPerson, false);
                dev.movingcastle.castlelib.client.combat.StrikeClient.noteClip(entity, started);
                continue;
            }
            if (table.get(en.index()).id().equals(dev.movingcastle.castlelib.anim.AnimSignalWiring.POSTURE)) {
                SliceDraw.notePosture(entity.getId(), en.arg(), en.duration()); // combat slice part 2: the posture layer draws what each player holds
                if (entity == mc.player) {
                    // combat slice 1b: the own client predicts the server's ticks from the posture it announced (the entry is delivered as any hold)
                    dev.movingcastle.castlelib.client.combat.StrikeClient.notePosture(en.arg(), en.duration());
                }
            }
            if (entity == mc.player && table.get(en.index()).id().equals(dev.movingcastle.castlelib.anim.AnimSignalWiring.DODGE)) {
                // lq-344 S4: the server accepted the predicted dodge: it stands, and the entry is not delivered again (no restart)
                if (dev.movingcastle.castlelib.combat.dodge.client.DodgeClient.confirm()) continue;
            }
            deliver(level, entity, table.get(en.index()), en.index(), en.arg(), en.start(), en.duration(), partial, firstPerson, false);
        }
    }

    /**
     * lq-344 S3b: delivers a signal to an entity of this client as if the server had sent it now (the attacker's own strike
     * clip at the click; the server never echoes {@code strike} to the attacker). Same binding path, same layer cancels.
     * Returns the clip started, or null (no such signal in the table, no row, a release, or the clip refused).
     */
    public static ResourceLocation deliverLocal(LivingEntity entity, ResourceLocation signal, int duration, int arg) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return null;
        List<AnimSignalDef> table = defs;
        for (int i = 0; i < table.size(); i++) {
            if (!table.get(i).id().equals(signal)) continue;
            boolean firstPerson = entity == mc.player && mc.options.getCameraType().isFirstPerson();
            return deliver(level, entity, table.get(i), i, arg, level.getGameTime(), duration, mc.getTimer().getGameTimeDeltaPartialTick(false), firstPerson, true);
        }
        return null;
    }

    /**
     * {@link #deliverLocal} for a signal that began at game tick {@code start} (combat slice 1c: the own blow re-timed by the server's
     * correction restarts from its own click, so the clip catches up by the ticks that passed).
     */
    public static ResourceLocation deliverLocalFrom(LivingEntity entity, ResourceLocation signal, long start, int duration, int arg) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return null;
        List<AnimSignalDef> table = defs;
        for (int i = 0; i < table.size(); i++) {
            if (!table.get(i).id().equals(signal)) continue;
            boolean firstPerson = entity == mc.player && mc.options.getCameraType().isFirstPerson();
            return deliver(level, entity, table.get(i), i, arg, start, duration, mc.getTimer().getGameTimeDeltaPartialTick(false), firstPerson, true);
        }
        return null;
    }

    /**
     * Delivers one entry and logs one DEBUG line (castle-lib-anim's harness reads which variant played from it):
     * {@code [castlelib] anim signal <id> arg <arg> dur <duration> <local|server> entity <entityId> clip <clip id|none>}.
     * Goes to {@code logs/debug.log}; no string is built when DEBUG is off.
     */
    private static ResourceLocation deliver(ClientLevel level, LivingEntity entity, AnimSignalDef def, int index, int arg, long start,
                                            int duration, float partial, boolean firstPerson, boolean local) {
        ResourceLocation clip = deliver(level, entity, def, index, arg, start, duration, partial, firstPerson);
        NeoForge.EVENT_BUS.post(new AnimSignalCueEvent(entity, def.id(), arg, start, duration, firstPerson, clip)); // lq-378: the cue hook
        if (SIGNAL_LOG || LOGGER.isDebugEnabled()) {
            logLine("[castlelib] anim signal {} arg {} dur {} {} entity {} clip {}", def.id(), arg, duration, local ? "local" : "server",
                    entity.getId(), clip == null ? "none" : clip);
        }
        return clip;
    }

    /** lq-344 S3h: INFO when {@code -Dcastlelib.anim.signalLog=true} (the harness client writes no DEBUG), else DEBUG. Callers guard it. */
    private static void logLine(String format, Object... args) {
        if (SIGNAL_LOG) LOGGER.info(format, args);
        else LOGGER.debug(format, args);
    }

    private static ResourceLocation deliver(ClientLevel level, LivingEntity entity, AnimSignalDef def, int index, int arg, long start,
                                            int duration, float partial, boolean firstPerson) {
        if (duration > 0 && def.id().equals(dev.movingcastle.castlelib.anim.AnimSignalWiring.STRIKE)
                && dev.movingcastle.castlelib.combat.posture.PostureBlows.has(arg)) {
            // combat slice part 2: a posture blow is drawn pose to pose from its start posture (no binding row plays for it)
            ResourceLocation blow = SliceDraw.blowClip(entity, arg, duration);
            if (blow != null) {
                for (AnimClipDef.Layer layer : def.cancels()) AnimPlayer.stopLayer(entity, layer);
                double elapsedBlow = level.getGameTime() + partial - start;
                if (AnimPlayer.start(entity, blow, AnimSignalMath.startOffset(elapsedBlow), true, false, false)) return blow;
                return null;
            }
        }
        BindingTable.Row row = AnimBindings.resolve(index, arg, entity, firstPerson);
        if (row == null) {
            if (NO_ROW_LOGGED.add(def.id())) LOGGER.debug("[castlelib] anim signal {} has no binding row; nothing plays", def.id());
            return null;
        }
        if (duration == 0) { // a release
            AnimPlayer.stop(entity, row.clip());
            forget(entity.getId(), row.clip());
            return null;
        }
        double elapsed = level.getGameTime() + partial - start;
        if (def.hold() && elapsed >= duration) return null; // a held body whose time is already up
        for (AnimClipDef.Layer layer : def.cancels()) AnimPlayer.stopLayer(entity, layer);
        if (AnimPlayer.start(entity, row.clip(), AnimSignalMath.startOffset(elapsed), true, false, def.hold())) {
            if (def.hold()) schedule(entity.getId(), row.clip(), start + duration);
            return row.clip();
        }
        return null;
    }

    // ---- the end of a held clip ----

    private static void schedule(int entityId, ResourceLocation clip, long end) {
        forget(entityId, clip);
        DUE.add(new Due(entityId, clip, end));
        if (ender == null) {
            ender = new Ender();
            NeoForge.EVENT_BUS.register(ender);
        }
    }

    private static void forget(int entityId, ResourceLocation clip) {
        DUE.removeIf(d -> d.entityId() == entityId && d.clip().equals(clip));
        if (DUE.isEmpty()) stopEnder();
    }

    private static void stopEnder() {
        if (ender != null) {
            NeoForge.EVENT_BUS.unregister(ender);
            ender = null;
        }
    }

    /** Held clips waiting for their end (tests). */
    static int waiting() {
        return DUE.size();
    }

    /** The tick listener, registered only while a held clip waits. */
    public static final class Ender {
        @SubscribeEvent
        public void onTick(ClientTickEvent.Post event) {
            ClientLevel level = Minecraft.getInstance().level;
            if (level == null) {
                clear();
                return;
            }
            long now = level.getGameTime();
            for (Iterator<Due> it = DUE.iterator(); it.hasNext(); ) {
                Due d = it.next();
                if (d.endTick() > now) continue;
                it.remove();
                if (level.getEntity(d.entityId()) instanceof LivingEntity le) AnimPlayer.stop(le, d.clip());
            }
            if (DUE.isEmpty()) stopEnder();
        }
    }
}
