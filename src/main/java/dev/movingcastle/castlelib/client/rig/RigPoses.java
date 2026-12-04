package dev.movingcastle.castlelib.client.rig;

import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.RigPoseDef;
import dev.movingcastle.castlelib.rig.RigPoseTimeline;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rig P4a: named player poses from code or data, played on the client with {@link #play}, {@link #hold} and {@link #stop}.
 * A port mod registers a pose once and drives it from its own client code (for example the handler of a cast start
 * packet it already has); there is no network here.
 *
 * <pre>{@code
 * // once, after client setup (or ship assets/<ns>/rig/poses/raise.json, id "<ns>:raise", which replaces a code pose)
 * RigPoses.register(ResourceLocation.fromNamespaceAndPath("mymod", "raise"), RigPoseDef.builder()
 *     .channel("shoulder", "flexion", "main", 110)
 *     .channel("elbow", "flexion", "main", 40)
 *     .channel("wrist", "flexion", "main", -30).build());
 * // on the cast start packet (client): blend in 6 ticks, hold 20, blend out 8
 * RigPoses.play(player, id, 6, 20, 8);
 * // or hold until the cast ends
 * RigPoses.hold(player, id, 6);  ...  RigPoses.stop(player, id, 8);
 * }</pre>
 *
 * <p><b>Bend channels.</b> Elbow, wrist, knee and waist draw only when the rig layers are opted in
 * ({@link RigLayers#active()}). Castle Lib already opts the player layers in (vanilla and slim player model and the four
 * player armour layers) in its own client setup, so a pose for a player draws its bends with no step from the port. A port
 * that wants the bends on another humanoid model calls {@code RigLayers.register(ModelLayers.X)} in its own client setup,
 * before the first resource reload. With Bendable Cuboids loaded the hinges are off and only the angle channels (shoulder,
 * neck, hip) pose.
 *
 * <p><b>Cost.</b> Castle Lib adds one {@link RigPoseEvent} listener straight on the game bus (not through
 * {@link RigPose#listen}, which would keep the event firing for good). It runs only while {@link RigPose#firing()}, and
 * {@link RigPose#activate} is called when the first playback starts and {@link RigPose#deactivate} when the last one ends
 * (expired, stopped, entity left, logout). An entity nobody posed costs one map miss.
 *
 * <p>Times are ticks; a playback's time is {@code entity.tickCount + partialTick}. Several poses on one entity apply in
 * start order; {@code set} blends on top of what the model already has, {@code add} adds. Clamping is the event's.
 * A playing pose keeps the definition it started with until it ends: a data reload (F3+T) changes only later plays.
 * A pose file with an unknown {@code mode} or {@code view} is refused whole (see {@link RigPoseDef#parse}).
 * Client thread only.
 */
public final class RigPoses {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static final Object SOURCE = new Object();

    private static final Map<ResourceLocation, RigPoseDef> CODE = new ConcurrentHashMap<>();
    private static volatile Map<ResourceLocation, RigPoseDef> data = Map.of();
    /** Ids already warned about as unknown (play of an unregistered pose). */
    private static final Set<ResourceLocation> WARNED_UNKNOWN = new HashSet<>();
    /** Pose id + row already warned about as failed. */
    private static final Set<String> WARNED_ROW = new HashSet<>();
    private static final Map<Integer, Holder> PLAYING = new HashMap<>();
    /** Wall time of the last expiry sweep (ns); at most one sweep per {@link #SWEEP_NS}, i.e. about once per frame. */
    private static long lastSweep;
    private static final long SWEEP_NS = 15_000_000L;
    private static boolean initialised;

    private RigPoses() {
    }

    /** One entity's playbacks plus the entity (its {@code tickCount} dates the expiry sweep). */
    private static final class Holder {
        final LivingEntity entity;
        final List<Playback> list = new ArrayList<>(2);

        Holder(LivingEntity entity) {
            this.entity = entity;
        }
    }

    private static final class Playback {
        final ResourceLocation id;
        final RigPoseDef def;
        final RigPoseTimeline line;

        Playback(ResourceLocation id, RigPoseDef def, RigPoseTimeline line) {
            this.id = id;
            this.def = def;
            this.line = line;
        }
    }

    /** Castle Lib's own client setup: adds the three game-bus listeners. Idempotent. */
    public static synchronized void init() {
        if (initialised) return;
        initialised = true;
        NeoForge.EVENT_BUS.addListener(RigPoseEvent.class, RigPoses::onPose);
        NeoForge.EVENT_BUS.addListener(EntityLeaveLevelEvent.class, RigPoses::onLeave);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, e -> clear());
    }

    // ---- registry ----

    /** Registers a code pose. Throws IllegalStateException when a code pose with this id exists. Data may replace it. */
    public static void register(ResourceLocation id, RigPoseDef def) {
        if (CODE.putIfAbsent(id, def) != null) throw new IllegalStateException("rig pose " + id + " is already registered");
    }

    /** The ids of every code and data pose, as a read-only snapshot (commands, tab completion). */
    public static java.util.Set<ResourceLocation> ids() {
        Set<ResourceLocation> all = new HashSet<>(CODE.keySet());
        all.addAll(data.keySet());
        return java.util.Collections.unmodifiableSet(all);
    }

    /** The pose for an id (data first, then code), or null. */
    public static RigPoseDef get(ResourceLocation id) {
        RigPoseDef d = data.get(id);
        return d != null ? d : CODE.get(id);
    }

    // ---- playback ----

    /** Blend in, hold {@code hold} ticks, blend out. Client side only; an unknown id is one WARN and a no-op. */
    public static void play(LivingEntity entity, ResourceLocation id, int blendIn, int hold, int blendOut) {
        start(entity, id, new RigPoseTimeline(entity.tickCount, blendIn, Math.max(0, hold), blendOut));
    }

    /** Blend in and hold until {@link #stop}. */
    public static void hold(LivingEntity entity, ResourceLocation id, int blendIn) {
        start(entity, id, RigPoseTimeline.held(entity.tickCount, blendIn));
    }

    /** Fades the pose out over {@code blendOut} ticks (it is then dropped). No-op when it is not playing. */
    public static void stop(LivingEntity entity, ResourceLocation id, int blendOut) {
        Holder h = PLAYING.get(entity.getId());
        if (h == null) return;
        for (Playback p : h.list) {
            if (p.id.equals(id)) p.line.stop(entity.tickCount, blendOut);
        }
    }

    /** Drops every pose of the entity at once. */
    public static void stopAll(LivingEntity entity) {
        drop(entity.getId());
    }

    /** True while the pose plays or fades out on the entity. */
    public static boolean isPlaying(LivingEntity entity, ResourceLocation id) {
        Holder h = PLAYING.get(entity.getId());
        if (h == null) return false;
        for (Playback p : h.list) {
            if (p.id.equals(id) && !p.line.expired(entity.tickCount)) return true;
        }
        return false;
    }

    private static void start(LivingEntity entity, ResourceLocation id, RigPoseTimeline line) {
        if (!entity.level().isClientSide()) return;
        RigPoseDef def = get(id);
        if (def == null) {
            if (WARNED_UNKNOWN.add(id)) LOGGER.warn("[castlelib] rig pose {} is not registered; play ignored", id);
            return;
        }
        boolean wasEmpty = PLAYING.isEmpty();
        Holder h = PLAYING.computeIfAbsent(entity.getId(), k -> new Holder(entity));
        h.list.removeIf(p -> p.id.equals(id)); // a replay restarts, at the end of the start order
        h.list.add(new Playback(id, def, line));
        if (wasEmpty) RigPose.activate(SOURCE);
    }

    private static void drop(int entityId) {
        if (PLAYING.remove(entityId) != null && PLAYING.isEmpty()) RigPose.deactivate(SOURCE);
    }

    static synchronized void clear() {
        if (!PLAYING.isEmpty()) {
            PLAYING.clear();
            RigPose.deactivate(SOURCE);
        }
    }

    private static void onLeave(EntityLeaveLevelEvent e) {
        if (PLAYING.isEmpty() || !e.getLevel().isClientSide()) return;
        drop(e.getEntity().getId());
    }

    /** Body yaw (degrees) the sources added in the event just fired; read and zeroed by {@link #takeBodyYaw()}. */
    private static float bodyYawAcc;

    /** Rig lq-197 part 2: the body turn the last pose event summed (weight x pose yaw, mirrored); zeroes it. Third person only. */
    public static float takeBodyYaw() {
        float y = bodyYawAcc;
        bodyYawAcc = 0F;
        return y;
    }

    /**
     * Animation batch 1 needs: adds degrees to the body-yaw accumulator of the event being fired (one accumulator; the new
     * stack's listener runs after this class's, which zeroes it at the start of each event). Third person only: the caller checks.
     */
    public static void addBodyYaw(float degrees) {
        bodyYawAcc += degrees;
    }

    /**
     * The strongest weight (0 to 1) of a playing pose with {@code "item": {"aim": true}} on {@code entity} at
     * {@code partialTick}; 0 when none. One map miss for an entity nobody posed.
     */
    public static float aimWeight(LivingEntity entity, float partialTick) {
        if (PLAYING.isEmpty()) return 0F;
        Holder h = PLAYING.get(entity.getId());
        if (h == null) return 0F;
        double t = entity.tickCount + partialTick;
        double best = 0;
        for (int i = 0, n = h.list.size(); i < n; i++) {
            Playback p = h.list.get(i);
            if (!p.def.itemAim() || !p.def.view().shows(false) || p.line.expired(t)) continue;
            best = Math.max(best, p.line.weight(t));
        }
        return (float) Math.min(1.0, best);
    }

    /**
     * Rig review finding 1: the leg a playing pose of {@code entity} holds in the air ("free_foot"): 0 none, 1 right,
     * 2 left. The first live pose with the key wins. One map miss for an entity nobody posed.
     */
    public static int freeFoot(LivingEntity entity, float partialTick) {
        if (PLAYING.isEmpty()) return 0;
        Holder h = PLAYING.get(entity.getId());
        if (h == null) return 0;
        double t = entity.tickCount + partialTick;
        boolean left = entity.getMainArm() == HumanoidArm.LEFT;
        for (int i = 0, n = h.list.size(); i < n; i++) {
            Playback p = h.list.get(i);
            String f = p.def.freeFoot();
            if (f == null || p.line.expired(t) || p.line.weight(t) <= 0) continue;
            return RigJoints.LEFT.equals(RigPoseDef.resolveSide(f, left)) ? 2 : 1;
        }
        return 0;
    }

    private static void onPose(RigPoseEvent e) {
        bodyYawAcc = 0F;
        sweep();
        LivingEntity entity = e.entity();
        Holder h = PLAYING.get(entity.getId());
        if (h == null) return;
        List<Playback> l = h.list;
        double t = entity.tickCount + e.partialTick();
        boolean left = entity.getMainArm() == HumanoidArm.LEFT;
        for (Iterator<Playback> it = l.iterator(); it.hasNext(); ) {
            Playback p = it.next();
            if (p.line.expired(t)) {
                it.remove();
                continue;
            }
            double w = p.line.weight(t);
            if (w <= 0 || !p.def.view().shows(e.firstPerson())) continue;
            apply(e, p, w, left);
            if (!e.firstPerson()) bodyYawAcc += (float) (w * p.def.bodyYaw(left));
        }
        if (l.isEmpty()) drop(entity.getId());
    }

    /**
     * At most once per frame (a 15 ms wall-clock gate, no extra listener): drops every finished or stopped playback and
     * every entity that was removed, including entities that are loaded but never drawn, so {@link RigPose#firing()} ends.
     */
    private static void sweep() {
        long now = System.nanoTime();
        if (now - lastSweep < SWEEP_NS) return;
        lastSweep = now;
        for (Iterator<Holder> it = PLAYING.values().iterator(); it.hasNext(); ) {
            Holder h = it.next();
            int tick = h.entity.tickCount;
            h.list.removeIf(p -> p.line.expired(tick));
            if (h.list.isEmpty() || h.entity.isRemoved()) it.remove();
        }
        if (PLAYING.isEmpty()) RigPose.deactivate(SOURCE);
    }

    private static void apply(RigPoseEvent e, Playback p, double w, boolean left) {
        boolean add = p.def.mode() == RigPoseDef.Mode.ADD;
        for (RigPoseDef.Row r : p.def.rows()) {
            try {
                double deg = p.def.degFor(r, left);
                String side = RigPoseDef.resolveSide(r.side(), left);
                if (RigPoseDef.BOTH.equals(side)) {
                    one(e, r, RigJoints.RIGHT, w, add, deg);
                    one(e, r, RigJoints.LEFT, w, add, deg);
                } else {
                    one(e, r, side, w, add, deg);
                }
            } catch (IllegalArgumentException ex) {
                if (WARNED_ROW.add(p.id + "/" + r)) LOGGER.warn("[castlelib] rig pose {}: row {} failed ({}); skipped", p.id, r, ex.getMessage());
            }
        }
    }

    private static void one(RigPoseEvent e, RigPoseDef.Row r, String side, double w, boolean add, double deg) {
        double delta = add ? RigPoseTimeline.blendAdd(w, deg)
                : RigPoseTimeline.setDelta(RigPoseMath.read(e.joints(), e, r.joint(), r.axis(), side), w, deg);
        e.add(r.joint(), r.axis(), side, delta); // the event clamps only what is added
    }

    // ---- data ----

    /** Reload listener for {@code assets/*}{@code /rig/poses/**.json}; registered beside {@link RigJointsReloader}. */
    public static final class Reloader extends SimplePreparableReloadListener<Map<ResourceLocation, RigPoseDef>> {
        private static final FileToIdConverter FILES = FileToIdConverter.json("rig/poses");

        @Override
        protected Map<ResourceLocation, RigPoseDef> prepare(ResourceManager manager, ProfilerFiller profiler) {
            Map<ResourceLocation, RigPoseDef> out = new HashMap<>();
            RigJoints joints = RigJointsReloader.current();
            for (Map.Entry<ResourceLocation, Resource> en : FILES.listMatchingResources(manager).entrySet()) {
                ResourceLocation id = FILES.fileToId(en.getKey());
                String source = en.getKey() + " (" + en.getValue().sourcePackId() + ")";
                try (Reader reader = en.getValue().openAsReader()) {
                    RigPoseDef def = RigPoseDef.parse(JsonParser.parseReader(reader), joints, source);
                    if (def != null) out.put(id, def);
                } catch (Exception ex) {
                    LOGGER.warn("[castlelib] rig pose {} skipped ({})", source, ex.toString());
                }
            }
            return out;
        }

        @Override
        protected void apply(Map<ResourceLocation, RigPoseDef> poses, ResourceManager manager, ProfilerFiller profiler) {
            for (ResourceLocation id : poses.keySet()) {
                if (CODE.containsKey(id)) LOGGER.info("[castlelib] rig pose {}: data replaces the code pose", id);
            }
            data = Map.copyOf(poses);
            LOGGER.info("[castlelib] rig poses: {} from data, {} from code", poses.size(), CODE.size());
        }
    }
}
