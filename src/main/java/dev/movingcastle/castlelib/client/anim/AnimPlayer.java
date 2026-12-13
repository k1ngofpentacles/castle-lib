package dev.movingcastle.castlelib.client.anim;

import dev.movingcastle.castlelib.api.anim.AnimMarkerEvent;
import dev.movingcastle.castlelib.client.rig.PoseStates;
import dev.movingcastle.castlelib.client.rig.RigPose;
import dev.movingcastle.castlelib.client.rig.RigBaseState;
import dev.movingcastle.castlelib.client.rig.RigDebug;
import dev.movingcastle.castlelib.client.rig.RigPoseEvent;
import dev.movingcastle.castlelib.client.rig.RigPoseMath;
import dev.movingcastle.castlelib.client.rig.RigPoses;
import dev.movingcastle.castlelib.rig.anim.AnimBodyYaw;
import dev.movingcastle.castlelib.rig.RigPoseDef;
import dev.movingcastle.castlelib.rig.RigPoseTimeline;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import dev.movingcastle.castlelib.rig.anim.AnimMask;
import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.math.RigRootTurn;
import dev.movingcastle.castlelib.rig.anim.AnimStack;
import dev.movingcastle.castlelib.rig.anim.AnimSwitches;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

/**
 * Animation batch 0 part B: plays clips on the client through one {@link RigPoseEvent} listener at
 * {@link EventPriority#LOW} (after {@code RigPoses}, so a tell beats a cast pose). Nothing is registered with the rig
 * until something plays: {@link RigPose#activate} on the first playback, {@link RigPose#deactivate} when the last ends,
 * leaves or logs out. An entity nobody animated costs one map miss (the listener returns at once), and while nothing plays
 * the event does not fire at all.
 *
 * <p>Applied bottom to top: locomotion, gesture, action, tell (a {@code set} blends toward the sample from what is below,
 * {@code add} adds weight x value), then offset (always additive), capped on the groups the tell layer holds. In the
 * first-person pass only clips whose view shows there apply, and only their arm groups. Client thread only.
 */
public final class AnimPlayer {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static final Object SOURCE = new Object();
    private static final AnimClipDef.Layer[] ORDER = dev.movingcastle.castlelib.rig.anim.AnimMix.ORDER; // locomotion, gesture, action, tell, offset
    private static final int ARMS = AnimMask.G_MAIN_ARM | AnimMask.G_OFF_ARM;

    private static final class Held {
        final LivingEntity entity;
        final AnimStack stack = new AnimStack();
        /** Canon M1: the inertia state per view (0 drawn, 1 first person), made at the first frame it is on. */
        AnimInertiaHook.State inertiaDrawn, inertiaFirst;
        /** PROVISIONAL(dodge-roll-v1): the root's rotation writer per view (the last triple it wrote), made when a clip first writes the root's rotation. */
        RigRootTurn turnDrawn, turnFirst;
        /** PROVISIONAL(idle-is-the-base): the base pass's own root rotation writer (drawn pass only), made at its first use. */
        RigRootTurn turnBase;
        /** PROVISIONAL(idle-base-yields-aiming-arm): the base's arm yield per arm (0 the idle's rows in full, 1 vanilla's own pose), and the time it was last stepped (NaN: never). Shared by both views. */
        double yieldRight, yieldLeft, yieldAt = Double.NaN;

        Held(LivingEntity entity) {
            this.entity = entity;
        }
    }

    /** Per-playback client data, kept in {@link AnimStack.Playback#client}. */
    private static final class Data {
        final ResolvedClip resolved;
        final ResourceLocation state;
        /** lq-344 S3t: the items a {@code hide_item} clip hid, as held at its start (null: that hand is not hidden). */
        net.minecraft.world.item.Item hidMain, hidOff;
        /** The slice's live-row binding of this clip (the head keys, {@link SliceLive}), or null: the great majority of clips. */
        SliceLive.Binding live;
        /** PROVISIONAL(posture-swap-arm-rows): the head-key row (0..{@code HeadKeys.N}) of each clip channel, -1 for none; made on first need (a swap's successor plays in the clip's layer). */
        int[] keyRowOf;

        int[] keyRowOf(AnimClipDef def) {
            if (keyRowOf == null) keyRowOf = live != null ? live.rowOf() : dev.movingcastle.castlelib.rig.anim.SliceLiveMath.rowMap(def);
            return keyRowOf;
        }

        Data(ResolvedClip resolved, ResourceLocation state) {
            this.resolved = resolved;
            this.state = state;
        }
    }

    private static final it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<Held> PLAYING = new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>(); // triage row 25: int keys, no boxing per pose event
    private static final Set<ResourceLocation> WARNED_UNKNOWN = new HashSet<>();
    private static final Set<ResourceLocation> WARNED_FAIL = new HashSet<>();
    private static final float[] SCRATCH = new float[AnimClipDef.MAX_CHANNELS];
    private static final double[] WEIGHT = new double[6];
    /**
     * PROVISIONAL(posture-swap-arm-rows): the swap chains of the current layer (the distinct {@link AnimStack.Playback#keyCurve} objects of its playbacks,
     * {@link #chains} of them; a chain is the playbacks whose keyCurve or {@link AnimStack.Playback#ownCurve} is that object) and, per chain and head-key row,
     * the share {@code prod(1 - w)} of what the row held before the layer that the chain's set-mode writes so far have kept. The layer's other writers (a carry
     * still fading after a raise, a blow) are not counted: their kept share cancels out of the successor's weight ({@link dev.movingcastle.castlelib.rig.anim.SliceSwap#keyRowWeight}).
     * Tracked only for a layer in which a swap's successor plays; a fifth chain in one layer (never seen) keeps the engine's own handover.
     */
    private static final AnimStack.KeyCurve[] CHAIN = new AnimStack.KeyCurve[4];
    private static final double[][] KEEP = new double[CHAIN.length][dev.movingcastle.castlelib.rig.anim.HeadKeys.N];
    private static int chains;

    /** The chain slot of {@code p} in the current layer ({@link #CHAIN}), or -1: not a writer of a swap chain. */
    private static int chainOf(AnimStack.Playback p) {
        for (int j = 0; j < chains; j++) if (CHAIN[j] == p.keyCurve || CHAIN[j] == p.ownCurve) return j;
        return -1;
    }
    private static final AnimMarkerEvent MARKER_EVENT = new AnimMarkerEvent();
    private static LivingEntity markerEntity;
    private static final AnimStack.MarkerSink SINK = AnimPlayer::fireMarker;
    private static long lastSweep;
    private static final long SWEEP_NS = 15_000_000L;
    private static boolean initialised;

    private AnimPlayer() {
    }

    /** Castle Lib's own client setup: adds the game-bus listeners. Idempotent. */
    public static synchronized void init() {
        if (initialised) return;
        initialised = true;
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, RigPoseEvent.class, AnimPlayer::onBase); // PROVISIONAL(idle-is-the-base): before the lean, the sneak walk, the data poses and the layers
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, RigPoseEvent.class, AnimPlayer::onPose);
        NeoForge.EVENT_BUS.addListener(EntityLeaveLevelEvent.class, AnimPlayer::onLeave);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, e -> clear());
    }

    // ---- control (the public facade is api.anim.Anim) ----

    /**
     * Starts a clip. {@code bySignal}: started by a server signal (part C); {@code predicted}: the local player's own
     * predicted tell. Returns false when refused (unknown clip, a tell clip with neither flag or a predicted one for another
     * entity, the group gate, or not the client).
     */
    public static boolean start(LivingEntity entity, ResourceLocation id, double startTicks, boolean bySignal, boolean predicted, boolean hold) {
        if (!entity.level().isClientSide()) return false;
        AnimClipDef def = AnimClips.get(id);
        if (def == null) {
            if (WARNED_UNKNOWN.add(id)) LOGGER.warn("[castlelib] anim clip {} is not registered; play ignored", id);
            return false;
        }
        if (def.layer() == AnimClipDef.Layer.TELL && !bySignal) {
            if (!predicted || entity != Minecraft.getInstance().player) {
                if (WARNED_FAIL.add(id)) LOGGER.warn("[castlelib] anim clip {} is a tell clip: only a server signal (or the local player's predicted dodge) may start it; refused", id);
                return false;
            }
        }
        boolean wasEmpty = PLAYING.isEmpty();
        Held h = PLAYING.computeIfAbsent(entity.getId(), k -> new Held(entity));
        AnimStack.Playback p = h.stack.start(id, def, entity.getMainArm() == HumanoidArm.LEFT, entity.tickCount, startTicks, bySignal, predicted, hold);
        if (p == null) {
            if (h.stack.isEmpty()) drop(entity.getId());
            return false;
        }
        Data data = new Data(AnimClips.resolved(def), def.phase().kind() == AnimClipDef.PhaseKind.STATE ? ResourceLocation.tryParse(def.phase().stateId()) : null);
        data.live = SliceLive.bindingOf(id);
        p.client = data;
        if (data.live != null) p.keyCurve = SliceLive.takeCurve(entity, data.live); // PROVISIONAL(posture-swap-arm-rows): only the playback a stand/move swap started
        if (wasEmpty) RigPose.activate(SOURCE);
        if (def.suppressSwing()) suppressSeen = true;
        if (def.hideItem() != 0 || def.suppressEquip()) {
            Data d = (Data) p.client;
            if ((def.hideItem() & AnimClipDef.HIDE_MAIN) != 0 && !entity.getMainHandItem().isEmpty()) d.hidMain = entity.getMainHandItem().getItem();
            if ((def.hideItem() & AnimClipDef.HIDE_OFF) != 0 && !entity.getOffhandItem().isEmpty()) d.hidOff = entity.getOffhandItem().getItem();
            itemSeen = true;
        }
        if (entity == Minecraft.getInstance().player) {
            AnimViewCue.arm(def);
            AnimFirstPersonHand.arm(def);
        }
        return true;
    }

    /** True from the first start of a {@code suppress_swing} clip until nothing plays any more: the one boolean read of the swing hooks. */
    private static volatile boolean suppressSeen;

    /**
     * lq-344 S3b: true while a {@code suppress_swing} clip of the entity holds the arm group {@code group} ({@code AnimMask.G_MAIN_ARM}
     * or {@code G_OFF_ARM}) and shows in this view ({@code firstPerson}): started, not stopped, not expired. The swing hooks zero
     * vanilla's attack swing for that body then. Idle: one volatile boolean read.
     */
    public static boolean suppressesSwing(LivingEntity entity, int group, boolean firstPerson, float partialTick) {
        if (!suppressSeen) return false;
        Held h = PLAYING.get(entity.getId());
        if (h == null) return false;
        double now = entity.tickCount + partialTick;
        for (AnimClipDef.Layer layer : ORDER) {
            int count = h.stack.count(layer);
            for (int i = 0; i < count; i++) {
                AnimStack.Playback p = h.stack.get(layer, i);
                if (p.def.suppressSwing() && (p.claimed & group) != 0 && p.def.view().shows(firstPerson) && !p.stopped() && !p.expired(now)) return true;
            }
        }
        return false;
    }

    /** True from the first start of a {@code hide_item} or {@code suppress_equip} clip until nothing plays any more (lq-344 S3t). */
    private static volatile boolean itemSeen;

    /**
     * lq-344 S3t: true while a {@code hide_item} clip of the entity is playing (started, not stopped, not expired) and {@code drawn}, the
     * stack the item layer is about to draw for {@code hand}, is still the item that hand held at the clip's start. The layer then draws
     * an empty stack. Both views alike, whichever view the clip itself shows in (the item has left the hand; parity, decisions.md:708).
     * The drawn stack, not the slot: first person draws {@code ItemInHandRenderer}'s cached stack, which keeps the old item until the
     * renderer's next tick swaps it, so a test of the live slot would let the item flash back between the inventory sync and that
     * swap (executive review). Idle: one volatile boolean read.
     */
    public static boolean itemHidden(LivingEntity entity, net.minecraft.world.InteractionHand hand, net.minecraft.world.item.ItemStack drawn,
                                     float partialTick) {
        if (!itemSeen || drawn.isEmpty()) return false;
        Held h = PLAYING.get(entity.getId());
        if (h == null) return false;
        boolean main = hand == net.minecraft.world.InteractionHand.MAIN_HAND;
        net.minecraft.world.item.Item item = drawn.getItem();
        double now = entity.tickCount + partialTick;
        for (AnimClipDef.Layer layer : ORDER) {
            int count = h.stack.count(layer);
            for (int i = 0; i < count; i++) {
                AnimStack.Playback p = h.stack.get(layer, i);
                if (p.def.hideItem() == 0 || p.stopped() || p.expired(now)) continue;
                Data d = (Data) p.client;
                if (d != null && (main ? d.hidMain : d.hidOff) == item) return true;
            }
        }
        return false;
    }

    /**
     * lq-344 S3t: true while a {@code suppress_equip} clip that holds {@code group} ({@code G_MAIN_ARM} / {@code G_OFF_ARM}) plays on the
     * local player (started, not stopped, not expired): vanilla's first-person re-equip dip is not started for that hand. Whichever
     * view the clip itself shows in, as {@link #itemHidden}: a third-person pick still holds the dip when the player turns first
     * person on mid-clip (castle-lib-anim run 19, parity decisions.md:708). Idle: one volatile boolean read.
     */
    public static boolean suppressesEquip(LivingEntity entity, int group) {
        if (!itemSeen) return false;
        Held h = PLAYING.get(entity.getId());
        if (h == null) return false;
        double now = entity.tickCount;
        for (AnimClipDef.Layer layer : ORDER) {
            int count = h.stack.count(layer);
            for (int i = 0; i < count; i++) {
                AnimStack.Playback p = h.stack.get(layer, i);
                if (p.def.suppressEquip() && (p.claimed & group) != 0 && !p.stopped() && !p.expired(now)) return true;
            }
        }
        return false;
    }

    /** True while any entity has a clip stack (the one-check idle test of the held-item hooks). */
    static boolean anyPlaying() {
        return !PLAYING.isEmpty();
    }

    /** The entity's stack, or null when nothing was started on it (read-only use: the eye motion, the commands). */
    static AnimStack stackOf(LivingEntity entity) {
        Held h = PLAYING.get(entity.getId());
        return h == null ? null : h.stack;
    }

    /** Stops everything playing on the entity (blends out). Returns how many playbacks were still playing. */
    public static int stopAll(LivingEntity entity) {
        Held h = PLAYING.get(entity.getId());
        if (h == null) return 0;
        int n = 0;
        for (AnimClipDef.Layer layer : AnimClipDef.Layer.values()) n += h.stack.stopLayer(layer, entity.tickCount);
        return n;
    }

    private static final String[] GROUP_NAMES = {"head", "trunk", "main_arm", "off_arm", "legs", "root"};

    /** The {@code layers} command: one line per playing clip, per layer (lowest first): its claimed groups and their weights now. */
    public static java.util.List<String> describe(LivingEntity entity, float partialTick) {
        java.util.List<String> out = new java.util.ArrayList<>();
        String sneak = SneakWalk.describe(entity, partialTick); // canon T4 part B: the sneak layer is not a clip, but it is a layer
        if (sneak != null) out.add(sneak);
        String lean = dev.movingcastle.castlelib.client.rig.RigLookLean.describe(entity); // canon T4 part A: the look-down lean is a layer too
        if (lean != null) out.add(lean);
        Held h = PLAYING.get(entity.getId());
        if (h == null) return out;
        double now = entity.tickCount + partialTick;
        for (int li = ORDER.length - 1; li >= 0; li--) {
            AnimClipDef.Layer layer = ORDER[li];
            int count = h.stack.count(layer);
            for (int i = 0; i < count; i++) {
                AnimStack.Playback p = h.stack.get(layer, i);
                StringBuilder sb = new StringBuilder(layer.id).append(": ").append(p.id).append(" group ").append(p.def.group());
                if (p.stopped()) sb.append(" (stopping)");
                if (p.scrubbed()) sb.append(" (scrubbed)");
                sb.append("  t=").append(String.format(java.util.Locale.ROOT, "%.1f", p.clipTime(now)));
                for (int g = 0; g < GROUP_NAMES.length; g++) {
                    if ((p.claimed & (1 << g)) == 0) continue;
                    sb.append(' ').append(GROUP_NAMES[g]).append('=').append(String.format(java.util.Locale.ROOT, "%.2f", p.weight(1 << g, now)));
                }
                out.add(sb.toString());
            }
        }
        return out;
    }

    public static void stop(LivingEntity entity, ResourceLocation id) {
        Held h = PLAYING.get(entity.getId());
        if (h != null) h.stack.stop(id, entity.tickCount);
    }

    public static void stopLayer(LivingEntity entity, AnimClipDef.Layer layer) {
        Held h = PLAYING.get(entity.getId());
        if (h != null) h.stack.stopLayer(layer, entity.tickCount);
    }

    public static boolean isBusy(LivingEntity entity, AnimClipDef.Layer layer, AnimMask mask) {
        Held h = PLAYING.get(entity.getId());
        return h != null && h.stack.isBusy(layer, mask.groups(), entity.tickCount);
    }

    /**
     * True when a clip other than a slice clip has weight on the head, trunk, legs or root groups of this entity now (any layer; the arm groups do not
     * count, and a clip winding down still counts). The own camera's pose pass is gated on it (RigHeadEyeRecord).
     */
    public static boolean animatingHead(LivingEntity entity) {
        Held h = PLAYING.get(entity.getId());
        if (h == null) return false;
        int mask = AnimMask.G_HEAD | AnimMask.G_TRUNK | AnimMask.G_LEGS | AnimMask.G_ROOT;
        double now = entity.tickCount;
        for (AnimClipDef.Layer layer : AnimClipDef.Layer.values()) {
            int count = h.stack.count(layer);
            for (int i = 0; i < count; i++) {
                AnimStack.Playback p = h.stack.get(layer, i);
                if (!SliceDraw.isSliceClip(p.id) && (p.weighted(now) & mask) != 0) return true;
            }
        }
        return false;
    }

    /**
     * Round 2 part C (dump only, called by {@code RigDebug} while the pose dump is on): the entity's playing clips as the JSON member {@code "clips"}: per playback id,
     * layer, clip time in ticks at {@code now} (tickCount + partial) and the weight of each of the six groups (the idle's included, base or not). Allocates only the text.
     */
    public static void appendDumpClips(StringBuilder b, LivingEntity entity, double now) {
        b.append(", \"clips\": [");
        Held h = PLAYING.get(entity.getId());
        boolean first = true;
        if (h != null) {
            for (AnimClipDef.Layer layer : AnimClipDef.Layer.values()) {
                int count = h.stack.count(layer);
                for (int i = 0; i < count; i++) {
                    AnimStack.Playback p = h.stack.get(layer, i);
                    if (!first) b.append(", ");
                    first = false;
                    b.append("{\"id\": \"").append(p.id).append("\", \"layer\": \"").append(layer.name()).append("\", \"base\": ").append(p.def.base())
                            .append(", \"stopped\": ").append(p.stopped()).append(", \"time\": ").append(Math.round(p.clipTime(now) * 10000.0) / 10000.0).append(", \"w\": [");
                    for (int g = 0; g < 6; g++) b.append(g > 0 ? ", " : "").append(Math.round(p.weight(1 << g, now) * 10000.0) / 10000.0);
                    b.append("]}");
                }
            }
        }
        b.append(']');
    }

    public static boolean isPlaying(LivingEntity entity, ResourceLocation id) {
        Held h = PLAYING.get(entity.getId());
        return h != null && h.stack.isPlaying(id, entity.tickCount);
    }

    /**
     * The groups a hold row's clip may take back now ({@link AnimStack#reclaimable}): claimed by the clip, held neither by its
     * own playback nor by another active playback on its layer. 0 for an unknown clip.
     */
    public static int reclaimable(LivingEntity entity, ResourceLocation id) {
        AnimClipDef def = AnimClips.get(id);
        if (def == null) return 0;
        return reclaimable(entity, id, dev.movingcastle.castlelib.rig.anim.AnimGroups.claimed(def, entity.getMainArm() == HumanoidArm.LEFT));
    }

    /** {@link #reclaimable(LivingEntity, ResourceLocation)} with the clip's claimed mask given (a caller that cached it: the idle's per-tick watch). */
    public static int reclaimable(LivingEntity entity, ResourceLocation id, int claimed) {
        AnimClipDef def = AnimClips.get(id);
        if (def == null) return 0;
        Held h = PLAYING.get(entity.getId());
        return h == null ? claimed : h.stack.reclaimable(id, def.layer(), claimed, entity.tickCount);
    }

    /**
     * PROVISIONAL(idle-covered): true while the entity's stack has a playback other than the idle that is live (not expired), not stopped, in set mode and claims every
     * group of {@code idleClaimed} ({@link IdleDraw#covers}). One scan of the stack, no allocation.
     */
    static boolean covered(LivingEntity entity, int idleClaimed) {
        Held h = PLAYING.get(entity.getId());
        if (h == null) return false;
        double now = entity.tickCount;
        for (AnimClipDef.Layer layer : ORDER) {
            int count = h.stack.count(layer);
            for (int i = 0; i < count; i++) {
                AnimStack.Playback p = h.stack.get(layer, i);
                if (p.id.equals(IdleDraw.CLIP) || p.def.base() || p.expired(now)) continue;
                if (IdleDraw.covers(p.claimed, p.def.mode() == dev.movingcastle.castlelib.rig.RigPoseDef.Mode.SET, p.stopped(), idleClaimed)) return true;
            }
        }
        return false;
    }

    /** PROVISIONAL(posture-swap-arm-rows), until the user sees a walking start on film: the key-row curve a swap's successor continues from clip {@code id} on {@code entity} now ({@link AnimStack#keyCurve}), or null. */
    @Nullable
    public static AnimStack.KeyCurve keyCurve(LivingEntity entity, ResourceLocation id) {
        Held h = PLAYING.get(entity.getId());
        return h == null ? null : h.stack.keyCurve(id, entity.tickCount);
    }

    /**
     * PROVISIONAL(roll-wall-stop): jumps the clip {@code id} that is playing on {@code entity} to {@code clipTick}: a fresh playback of the same clip
     * starts there (a signal playback, as the roll's own was), and the stack cuts the old one over the new one's blend in
     * ({@link AnimStack#start}: the playbacks of one layer that share a group give way over the newer one's blend). That is the engine's own handover
     * for a tell clip: the inertialization ({@code AnimInertia}) skips the tell layer by design, so a snap from mid-roll to the recovery pose would
     * otherwise show. False when the clip is not playing.
     */
    public static boolean restartAt(LivingEntity entity, ResourceLocation id, double clipTick) {
        Held h = PLAYING.get(entity.getId());
        if (h == null || !h.stack.isPlaying(id, entity.tickCount)) return false;
        return start(entity, id, clipTick, true, false, false);
    }

    public static void scrub(LivingEntity entity, ResourceLocation id, double clipTick) {
        Held h = PLAYING.get(entity.getId());
        if (h != null) h.stack.scrub(id, clipTick);
    }

    private static void drop(int entityId) {
        if (PLAYING.remove(entityId) != null && PLAYING.isEmpty()) {
            suppressSeen = false; itemSeen = false;
            RigPose.deactivate(SOURCE);
        }
    }

    static synchronized void clear() {
        if (!PLAYING.isEmpty()) {
            PLAYING.clear();
            suppressSeen = false; itemSeen = false;
            RigPose.deactivate(SOURCE);
        }
    }

    private static void onLeave(EntityLeaveLevelEvent e) {
        if (PLAYING.isEmpty() || !e.getLevel().isClientSide()) return;
        drop(e.getEntity().getId());
    }

    /** At most once per frame (a 15 ms wall-clock gate): drops finished playbacks and removed entities, including undrawn ones. */
    private static void sweep() {
        long now = System.nanoTime();
        if (now - lastSweep < SWEEP_NS) return;
        lastSweep = now;
        for (Iterator<Held> it = PLAYING.values().iterator(); it.hasNext(); ) {
            Held h = it.next();
            if (h.entity.isRemoved() || h.stack.update(h.entity.tickCount) == 0) it.remove();
        }
        if (PLAYING.isEmpty()) {
            suppressSeen = false; itemSeen = false;
            RigPose.deactivate(SOURCE);
        }
    }

    // ---- per frame ----

    private static void onPose(RigPoseEvent e) {
        if (PLAYING.isEmpty()) return;
        sweep();
        LivingEntity entity = e.entity();
        Held h = PLAYING.get(entity.getId());
        if (h == null) return;
        double now = entity.tickCount + e.partialTick();
        if (h.stack.update(now) == 0) {
            drop(entity.getId());
            return;
        }
        boolean fp = e.firstPerson();
        AnimInertiaHook.State ist = null;
        if (AnimSwitches.inertia()) { // canon M1: off leaves the weight-ramp output untouched
            if (fp) ist = h.inertiaFirst != null ? h.inertiaFirst : (h.inertiaFirst = new AnimInertiaHook.State());
            else ist = h.inertiaDrawn != null ? h.inertiaDrawn : (h.inertiaDrawn = new AnimInertiaHook.State());
            ist.begin(h.stack, now);
        } else {
            h.inertiaDrawn = null;
            h.inertiaFirst = null;
        }
        inertia = ist;
        turnHeld = h;
        turnFp = fp;
        turnPartial = e.partialTick();
        // PROVISIONAL(keys-beyond-stance), until the four fast looks down and the backstep are filmed again: the chest turn the clips write this pass beyond the
        // key-bound posture's own (the backstep's root yaw and added waist, later the walk's strafe), known BEFORE the action layer steps the keys: a replay of
        // the root rotation and waist rotation writes of this pass from the same samples, weights and rules (SliceKeyTurn); 0 with no sampling when no other
        // clip turns the chest
        keyTurn = 0;
        try {
            keyTurn = KEY_TURN.extra(h.stack, now, fp, KEY_TURN_SOURCE, e, e, fp ? h.turnFirst : h.turnDrawn); // the hand pass: 0 (it draws no chest)
        } catch (RuntimeException ex) {
            if (WARNED_FAIL.add(KEY_TURN_ID)) LOGGER.warn("[castlelib] head keys: the chest turn replay failed ({}); the keys read the look as before", ex.toString());
            keyTurn = 0;
        }
        int tell = -1;
        double rootBest = 0;
        boolean rootHip = false;
        e.headAsOffset(true); // PROVISIONAL(head-follows-look): a clip's neck rows are an offset on the look, never a fixed angle
        try {
        for (AnimClipDef.Layer layer : ORDER) {
            int count = h.stack.count(layer);
            chains = 0; // PROVISIONAL(posture-swap-arm-rows): the swap chains' kept share of the key rows, only in a layer where a swap's successor plays
            for (int i = 0; i < count; i++) {
                AnimStack.KeyCurve c = h.stack.get(layer, i).keyCurve;
                if (c == null || chains == CHAIN.length) continue;
                boolean known = false;
                for (int j = 0; j < chains && !known; j++) known = CHAIN[j] == c;
                if (!known) {
                    CHAIN[chains] = c;
                    java.util.Arrays.fill(KEEP[chains++], 1.0);
                }
            }
            for (int i = 0; i < count; i++) {
                AnimStack.Playback p = h.stack.get(layer, i);
                AnimClipDef def = p.def;
                if (!def.view().shows(fp) || def.base()) continue; // a base clip is played by onBase
                try {
                    if (layer == AnimClipDef.Layer.OFFSET && tell < 0) tell = h.stack.tellHeld(now);
                    double best = play(e, entity, p, now, fp, tell);
                    if (best > rootBest) {
                        rootBest = best;
                        rootHip = def.rootHip();
                    }
                } catch (RuntimeException ex) {
                    if (WARNED_FAIL.add(p.id)) LOGGER.warn("[castlelib] anim clip {} failed ({}); skipped", p.id, ex.toString());
                }
            }
        }
        inertia = null;
        turnHeld = null;
        chains = 0;
        java.util.Arrays.fill(CHAIN, null); // no curve kept alive past the frame
        if (ist != null) ist.finish(e, now);
        } finally {
            e.headAsOffset(false);
        }
        if (rootBest > 0) e.rootPivotHip(rootHip);
    }

    // ---- PROVISIONAL(idle-is-the-base): the base pass ----

    private static final int[] ARM_BIT = {AnimMask.G_MAIN_ARM, AnimMask.G_OFF_ARM};

    /**
     * The base pass, before every other writer ({@link EventPriority#HIGHEST}): plays only the base playbacks of the entity's stack. Each row is an ADD of
     * {@code w * (v - rest)}: rest 0 on every channel except the shoulder's flexion and abduction, whose rest is the bob vanilla added to that arm this frame
     * ({@link RigBaseState}). An arm that vanilla poses absolutely (a bow, a crossbow, a spyglass, a block, any non-rest arm pose, or the use of an item with that arm's
     * hand) fades out of the idle ({@link BaseYield}); a punch swing does not. The channels are recorded in the event's base mask, not as a writer. No inertia, no key
     * rows, no swap chains. First person writes only the arm groups. Idle cost: one map lookup per drawn body; with the idle playing: one sample, up to 41 adds and 16
     * bob/yield reads per frame, no allocation (the dump allocates only while it is on).
     */
    private static void onBase(RigPoseEvent e) {
        if (PLAYING.isEmpty()) return;
        LivingEntity entity = e.entity();
        Held h = PLAYING.get(entity.getId());
        if (h == null) return;
        int count = h.stack.count(AnimClipDef.Layer.LOCOMOTION);
        boolean fp = e.firstPerson(), begun = false;
        double now = entity.tickCount + e.partialTick();
        for (int i = 0; i < count; i++) {
            AnimStack.Playback p = h.stack.get(AnimClipDef.Layer.LOCOMOTION, i);
            if (!p.def.base() || !p.def.view().shows(fp)) continue;
            if (!begun) {
                begun = true;
                e.baseWriting(true);
                stepYield(e, entity, h, p, now);
            }
            try {
                playBase(e, entity, h, p, now, fp);
            } catch (RuntimeException ex) {
                if (WARNED_FAIL.add(p.id)) LOGGER.warn("[castlelib] anim base clip {} failed ({}); skipped", p.id, ex.toString());
            }
        }
        if (begun) e.baseWriting(false);
    }

    /** True when {@code arm} (right or left) is posed by vanilla absolutely: not a rest arm pose, or the entity uses an item with that arm's hand. Reads the model's arm pose. */
    private static boolean yielding(RigPoseEvent e, LivingEntity entity, boolean right) {
        net.minecraft.client.model.HumanoidModel<?> hm = e.model();
        boolean rest = dev.movingcastle.castlelib.client.rig.RigOwnCarryPose.restArmPose(right ? hm.rightArmPose : hm.leftArmPose);
        boolean using = false;
        if (entity.isUsingItem()) {
            HumanoidArm arm = entity.getUsedItemHand() == net.minecraft.world.InteractionHand.MAIN_HAND ? entity.getMainArm() : entity.getMainArm().getOpposite();
            using = (arm == HumanoidArm.RIGHT) == right;
        }
        // round 2, R1: vanilla poses both arms from one two-handed pose (bow, crossbow), so the bracing arm yields too; R4: so does an arm our carry writer posed this frame
        boolean otherTwoHanded = (right ? hm.leftArmPose : hm.rightArmPose).isTwoHanded();
        boolean carried = dev.movingcastle.castlelib.client.rig.RigBaseState.carriedArm(right, e.firstPerson());
        return dev.movingcastle.castlelib.rig.anim.BaseYield.yields(rest, using, otherTwoHanded, carried);
    }

    /** Steps the entity's per-arm yield to {@code now} (once per frame: the second view of a frame has dt 0). The first step goes straight to the target. */
    private static void stepYield(RigPoseEvent e, LivingEntity entity, Held h, AnimStack.Playback p, double now) {
        boolean yr = yielding(e, entity, true), yl = yielding(e, entity, false);
        if (Double.isNaN(h.yieldAt) || now < h.yieldAt - 5.0) {
            h.yieldRight = yr ? 1.0 : 0.0;
            h.yieldLeft = yl ? 1.0 : 0.0;
            h.yieldAt = now;
            return;
        }
        double dt = now - h.yieldAt;
        if (dt <= 0) return;
        double rise = p.blendOutLen(AnimMask.G_MAIN_ARM), fall = p.blendInLen(AnimMask.G_MAIN_ARM); // the idle's own arm blend out (leaving) and in (returning)
        h.yieldRight = dev.movingcastle.castlelib.rig.anim.BaseYield.fade(h.yieldRight, yr, dt, rise, fall);
        h.yieldLeft = dev.movingcastle.castlelib.rig.anim.BaseYield.fade(h.yieldLeft, yl, dt, rise, fall);
        h.yieldAt = now;
    }

    private static void playBase(RigPoseEvent e, LivingEntity entity, Held h, AnimStack.Playback p, double now, boolean fp) {
        Data data = (Data) p.client;
        AnimClipDef def = p.def;
        double ct = p.clipTime(now);
        if (!fp) {
            markerEntity = entity;
            p.markers(ct, SINK);
        }
        for (int g = 0; g < 6; g++) WEIGHT[g] = p.weight(1 << g, now);
        if (!fp && def.rootCarriesGround()) dev.movingcastle.castlelib.client.rig.RigGroundFlag.note(WEIGHT[Integer.numberOfTrailingZeros(AnimMask.G_ROOT)]);
        def.sample(ct, SCRATCH);
        ResolvedClip.Entries en = data.resolved.forHand(p.leftHanded);
        net.minecraft.client.model.HumanoidModel<?> hm = e.model();
        RigBaseState.computeBob(hm);
        final boolean dump = RigDebug.dumping() && entity == Minecraft.getInstance().player;
        if (dump) RigBaseState.noteBase(WEIGHT, h.yieldRight, h.yieldLeft);
        final boolean rootPre = !fp && (def.mask().groups() & AnimMask.G_ROOT) != 0;
        if (rootPre) {
            // its own remembered triple: sharing the clips' writer would make a roll's Euler choice follow the idle's triple every frame (and the key turn's replay copies it)
            if (h.turnBase == null) h.turnBase = new RigRootTurn();
            AnimRootWrite.write(e, en, SCRATCH, WEIGHT, false, false, true, false, 0, h.turnBase);
        }
        for (int i = 0; i < en.n; i++) {
            int group = en.group[i];
            boolean arm = (group & ARMS) != 0;
            if (fp && !arm) continue;
            double w = WEIGHT[Integer.numberOfTrailingZeros(group)];
            if (rootPre && AnimRootWrite.rootTurn(en.channel[i])) continue; // written above, as one rotation
            double rest = 0;
            if (arm) {
                boolean right = en.part[i] == 2;
                w *= 1.0 - RigPoseTimeline.smoothstep(right ? h.yieldRight : h.yieldLeft); // the yield's linear clock eased as the engine eases a blend (no velocity kink at either end)
                RigJoints.Channel ch = en.channel[i];
                if (ch == RigJoints.Channel.X_ROT || ch == RigJoints.Channel.Z_ROT) {
                    float bob = RigBaseState.bob(right, ch == RigJoints.Channel.Z_ROT);
                    if (bob != 0F) rest = en.axis[i].fromChannel(en.side[i], bob); // the shoulder's rest is vanilla's bob of this frame
                }
            }
            if (w <= 0) continue;
            double v = en.flip[i] ? -SCRATCH[en.chan[i]] : SCRATCH[en.chan[i]];
            double delta = RigPoseTimeline.blendAdd(w, v - rest);
            double before = dump ? RigPoseMath.readResolved(e, en.axis[i], en.side[i], en.part[i], en.channel[i], en.hinge[i]) : 0;
            RigPoseMath.applyResolved(e, en.axis[i], en.side[i], en.part[i], en.channel[i], en.hinge[i], delta, true);
            if (dump) RigBaseState.noteRow(def.joint(en.chan[i]), def.axis(en.chan[i]), String.valueOf(en.side[i]),
                    RigPoseMath.readResolved(e, en.axis[i], en.side[i], en.part[i], en.channel[i], en.hinge[i]) - before);
        }
    }

    /** The inertia state of the frame being posed (client thread, set around the playback loop only). */
    private static AnimInertiaHook.State inertia;

    // PROVISIONAL(dodge-roll-v1): the root's rotation written as one rotation (AnimRootWrite). Scratch for one playback (client thread); nothing is allocated per frame.
    private static Held turnHeld;
    private static boolean turnFp;
    private static final double[] ROOT_NECK = new double[3];

    /** The per-entity, per-view root rotation writer (the last triple it wrote), made at its first use. */
    private static RigRootTurn rootTurnWriter() {
        RigRootTurn t = turnFp ? turnHeld.turnFirst : turnHeld.turnDrawn;
        if (t == null) {
            t = new RigRootTurn();
            if (turnFp) turnHeld.turnFirst = t;
            else turnHeld.turnDrawn = t;
        }
        return t;
    }

    /** The root as it now stands (written above, or left by earlier writers), in the clip's sample space: what a chest clip's neck rows take on. */
    private static void neckRoot(RigPoseEvent e, ResolvedClip.Entries en) {
        AnimRootWrite.scan(en);
        for (int k = 0; k < 3; k++) {
            double d = AnimRootWrite.rootDeg(e, k);
            ROOT_NECK[k] = AnimRootWrite.FLIP[k] ? -d : d;
        }
    }

    // PROVISIONAL(own-view-key-yaw), PROVISIONAL(keys-beyond-stance), until the four fast looks down and the backstep are filmed again: the head keys' chest
    // turn beyond the posture's own stance, replayed once per pass before the layers are written (the posture that steps the keys plays on the action layer,
    // the backstep on the tell layer after it)
    private static final SliceKeyTurn KEY_TURN = new SliceKeyTurn();
    private static final SliceKeyTurn.Source KEY_TURN_SOURCE = new SliceKeyTurn.Source() {
        @Override
        public ResolvedClip.Entries entries(AnimStack.Playback p) {
            Data d = (Data) p.client;
            return d == null ? null : d.resolved.forHand(p.leftHanded);
        }

        @Override
        public boolean own(AnimStack.Playback p) {
            Data d = (Data) p.client;
            return d != null && d.live != null && !d.live.blow();
        }

        @Override
        public void prepare(AnimStack.Playback p) {
            advancePhase(p, turnHeld.entity, turnPartial);
        }
    };
    private static float turnPartial;
    private static final ResourceLocation KEY_TURN_ID = ResourceLocation.fromNamespaceAndPath("castlelib", "head_keys_turn");
    /** The chest turn beyond the stance of the pass being posed (degrees; 0 when none), read by {@link SliceLive#apply}. */
    private static double keyTurn;

    /**
     * A distance, state or use clip's phase for this frame (a time clip has none). Idempotent within a frame: a second call at the same partial tick adds no
     * distance and reads the same state, so every pass of a frame (and the key turn's replay before the layers) sees the same clip time.
     */
    private static void advancePhase(AnimStack.Playback p, LivingEntity entity, float partial) {
        Data data = (Data) p.client;
        AnimClipDef def = p.def;
        if (def.phase().kind() == AnimClipDef.PhaseKind.DISTANCE) {
            double x = Mth.lerp(partial, entity.xo, entity.getX()), z = Mth.lerp(partial, entity.zo, entity.getZ());
            if (p.positionKnown) p.distancePx += Math.hypot(x - p.lastX, z - p.lastZ) * 16.0;
            p.positionKnown = true;
            p.lastX = x;
            p.lastZ = z;
            p.phase(def.phase().stridePx() > 0 ? p.distancePx / def.phase().stridePx() * def.length() : 0);
        } else if (def.phase().kind() == AnimClipDef.PhaseKind.STATE) {
            p.phase(data.state == null ? 0 : PoseStates.value(data.state, entity, partial) * def.length());
        } else if (def.phase().kind() == AnimClipDef.PhaseKind.USE) {
            p.phase(entity.isUsingItem() ? entity.getTicksUsingItem() + partial : 0); // the use clock: use ticks plus the partial tick
        }
    }

    /** Applies one playback. Returns its strongest weight on the root group (0 when none). */
    private static double play(RigPoseEvent e, LivingEntity entity, AnimStack.Playback p, double now, boolean fp, int tell) {
        Data data = (Data) p.client;
        AnimClipDef def = p.def;
        float partial = e.partialTick();
        advancePhase(p, entity, partial);
        double ct = p.clipTime(now);
        if (!fp) {
            markerEntity = entity;
            p.markers(ct, SINK);
        }
        for (int g = 0; g < 6; g++) WEIGHT[g] = p.weight(1 << g, now);
        if (def.bodyYawLook() && !fp) { // body_yaw: look: the drawn body turns toward the head (drawn only)
            float headYaw = Mth.rotLerp(partial, entity.yHeadRotO, entity.yHeadRot), bodyYaw = Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot);
            float d = AnimBodyYaw.delta(def, WEIGHT[Integer.numberOfTrailingZeros(AnimMask.G_TRUNK)], false, headYaw, bodyYaw);
            if (d != 0F) RigPoses.addBodyYaw(d);
        }
        def.sample(ct, SCRATCH);
        if (data.live != null) SliceLive.apply(entity, data.live, SCRATCH, partial, now, ct, p.leftHanded, fp, keyTurn); // the head keys: the weapon arm's rows by the look (PROVISIONAL(head-keys-v3)), less the chest turn beyond the stance (PROVISIONAL(keys-beyond-stance))
        // PROVISIONAL(rollhead-switch): a roll in "body" mode carries the head with the body: the neck rows stay the chest-relative angles they were authored
        // as (no chest conversion), write the head part (clamped) and the widened face rule is skipped for the frame
        final boolean carried = !fp && RollHeadSwitch.carried(p.id);
        if (carried) e.headCarried(true);
        if (!fp && def.viewFollowsHead()) { // DECIDED(own-view-follows-head-orientation, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)), DECIDED(roll-look-solve-aside, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)): the camera follows the head; the look solve stands aside by the clip's ramp
            double hw = WEIGHT[Integer.numberOfTrailingZeros(AnimMask.G_HEAD)];
            dev.movingcastle.castlelib.client.rig.RollView.note(hw, carried ? dev.movingcastle.castlelib.client.rig.RollView.lookWeight(def, ct, hw) : 1.0);
        }
        // DECIDED(roll-root-carries-ground, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)), DECIDED(cycle-root-carries-ground, USER 2026-12-12, It passes): the clip's root height row stands the figure on the ground; the leg contact
        // counts only for the rest of the pose (RigGroundFlag, drawn pass: the own first-person arms have no leg contact)
        if (!fp && def.rootCarriesGround()) dev.movingcastle.castlelib.client.rig.RigGroundFlag.note(WEIGHT[Integer.numberOfTrailingZeros(AnimMask.G_ROOT)]);
        ResolvedClip.Entries en = data.resolved.forHand(p.leftHanded);
        // PROVISIONAL(posture-swap-arm-rows), until the user sees a walking start on film: in a layer where a stand/move swap's successor plays, every set-mode
        // write of a head-key row by a writer of the swap chain is counted into its chain's KEEP (this layer's playbacks are written oldest first, the successor
        // last), and the successor writes its key rows with the weight that keeps the chain's writers on the predecessor's un-stopped blend-in; the layer's
        // other writers keep their own share (SliceSwap.keyRowWeight says why that sums to what the layer drew without the swap)
        final int chain = chains > 0 ? chainOf(p) : -1;
        final int[] keyOf = chain >= 0 ? data.keyRowOf(def) : null;
        final AnimStack.KeyCurve curve = keyOf != null ? p.keyCurve : null;
        boolean offset = p.layer == AnimClipDef.Layer.OFFSET;
        boolean add = dev.movingcastle.castlelib.rig.anim.AnimMix.adds(offset, def.mode(), false);
        double rootW = 0;
        // combat meshes stage A (user card 2026-12-11): while a slice posture or blow plays on the main arm, the hand pass writes its root and trunk rows too;
        // every other clip keeps the arms only. They turn nothing on the screen: the follow that drew the hand-pass arm on the body's whole pose
        // (RigPose.applyFirstPersonBody) is retired with the one-pass own body, and the root turn (RigPose.applyRoot) and the arms' waist follow
        // (RigPose.followWaist) run only on the body draw; so the hand pass's key turn is 0 (SliceKeyTurn.extra)
        final boolean wholeBody = fp && SliceDraw.drawing(entity, net.minecraft.world.InteractionHand.MAIN_HAND);
        // PROVISIONAL(dodge-roll-v1): the root's three rotation rows are written first, as ONE rotation (a roll turns right over, a blend takes the short way);
        // the neck rows of a "chest" clip then take on the root AS WRITTEN (wrapped), so the head offset and the drawn body agree
        final boolean rootPre = (def.mask().groups() & AnimMask.G_ROOT) != 0;
        if (rootPre) AnimRootWrite.write(e, en, SCRATCH, WEIGHT, fp, wholeBody, add, offset, tell, rootTurnWriter());
        if (!carried && def.chestNeckActive()) { // neck_rows "chest": the neck row plus the root's turn, so the offset draws what the row drew
            neckRoot(e, en);
            def.chestNeck(SCRATCH, ROOT_NECK[0], ROOT_NECK[1], ROOT_NECK[2]);
        }
        if (carried) e.headAsOffset(false); // the head rows write the part for this playback; restored below
        try {
        for (int i = 0; i < en.n; i++) {
            int group = en.group[i];
            if (fp && !wholeBody && (group & ARMS) == 0) continue;
            if (group == AnimMask.G_HEAD && SprintDraw.headOff(p.id)) continue; // DECIDED(sprint-head-offset): off with vanilla's View Bobbing option
            if (inertia != null && p.layer != AnimClipDef.Layer.TELL) inertia.touch(en, i, group);
            double w =WEIGHT[Integer.numberOfTrailingZeros(group)];
            if (w <= 0) continue;
            final int kr = keyOf != null && en.chan[i] < keyOf.length ? keyOf[en.chan[i]] : -1;
            if (curve != null && kr >= 0) w = dev.movingcastle.castlelib.rig.anim.SliceSwap.keyRowWeight(curve.at(group, now), KEEP[chain][kr], p.weightAtOnce(group, now));
            if (group == AnimMask.G_ROOT && w > rootW) rootW = w;
            if (rootPre && AnimRootWrite.rootTurn(en.channel[i])) continue; // written above, as one rotation
            double v = en.flip[i] ? -SCRATCH[en.chan[i]] : SCRATCH[en.chan[i]]; // a left-handed player's mirrored centre row (mirror_centre)
            double delta;
            if (dev.movingcastle.castlelib.rig.anim.AnimMix.adds(offset, def.mode(), en.add[i])) { // the one rule (AnimMix.adds); en.add: DECIDED(backstep-look, USER 2026-12-12 "It passes") add_joints, a joint added onto the pose inside a set-mode clip
                delta = RigPoseTimeline.blendAdd(w, v);
                if (offset && en.angle[i]) delta = AnimStack.capOffset((float) delta, (tell & group) != 0);
            } else {
                double cur = RigPoseMath.readResolved(e, en.axis[i], en.side[i], en.part[i], en.channel[i], en.hinge[i]);
                delta = RigPoseTimeline.setDelta(cur, w, v);
                if (kr >= 0) KEEP[chain][kr] *= 1 - w; // the share of the row before the layer this chain's lerp keeps
            }
            if (!carried && e.headIsOffset(en.part[i], en.channel[i])) { // the head offset is not clamped: a roll's chest turn rides in it; the draw keeps the neck in range
                double now0 = RigPoseMath.readResolved(e, en.axis[i], en.side[i], en.part[i], en.channel[i], en.hinge[i]);
                e.channel(en.part[i], en.channel[i], en.hinge[i], en.axis[i].toChannel(en.side[i], now0 + delta));
                continue;
            }
            RigPoseMath.applyResolved(e, en.axis[i], en.side[i], en.part[i], en.channel[i], en.hinge[i], delta, true); // the event clamps only what is added
        }
        } finally {
            if (carried) e.headAsOffset(true);
        }
        return rootW;
    }

    private static void fireMarker(AnimStack.Playback p, AnimClipDef.Marker m) {
        try {
            MARKER_EVENT.fill(markerEntity, p.id, m.id(), m.t());
            NeoForge.EVENT_BUS.post(MARKER_EVENT);
        } catch (RuntimeException ex) {
            LOGGER.warn("[castlelib] anim: an AnimMarkerEvent listener failed ({})", ex.toString());
        }
    }

    /** Debug (tests, harness): entities with anything playing. */
    public static int playingEntities() {
        return PLAYING.size();
    }
}
