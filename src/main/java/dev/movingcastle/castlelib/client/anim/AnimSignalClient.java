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
    private static volatile List<AnimSignalDef> defs = List.of();
    private static final Set<ResourceLocation> NO_ROW_LOGGED = new HashSet<>();
    private static final Set<Integer> BAD_INDEX_LOGGED = new HashSet<>();

    private record Due(int entityId, ResourceLocation clip, long endTick) {
    }

    private static final List<Due> DUE = new ArrayList<>();
    private static Ender ender;

    private AnimSignalClient() {
    }

    /** Installs the sink and the logout cleaner; called once from client setup. */
    public static void init() {
        AnimSignalPayloads.setClientSink(INSTANCE);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, e -> clear());
    }

    static void clear() {
        DUE.clear();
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
            AnimSignalDef def = table.get(en.index());
            BindingTable.Row row = AnimBindings.resolve(en.index(), en.arg(), entity, firstPerson);
            if (row == null) {
                if (NO_ROW_LOGGED.add(def.id())) LOGGER.debug("[castlelib] anim signal {} has no binding row; nothing plays", def.id());
                continue;
            }
            if (en.duration() == 0) { // a release
                AnimPlayer.stop(entity, row.clip());
                forget(entity.getId(), row.clip());
                continue;
            }
            double elapsed = level.getGameTime() + partial - en.start();
            if (def.hold() && elapsed >= en.duration()) continue; // a held body whose time is already up
            for (AnimClipDef.Layer layer : def.cancels()) AnimPlayer.stopLayer(entity, layer);
            if (AnimPlayer.start(entity, row.clip(), AnimSignalMath.startOffset(elapsed), true, false, def.hold()) && def.hold()) {
                schedule(entity.getId(), row.clip(), en.start() + en.duration());
            }
        }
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
