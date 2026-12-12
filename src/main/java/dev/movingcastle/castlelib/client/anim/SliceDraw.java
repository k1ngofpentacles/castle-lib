package dev.movingcastle.castlelib.client.anim;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.combat.moveset.Moveset;
import dev.movingcastle.castlelib.combat.posture.Posture;
import dev.movingcastle.castlelib.combat.posture.PostureBlows;
import dev.movingcastle.castlelib.client.rig.RigJointsReloader;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import dev.movingcastle.castlelib.rig.anim.SliceSet;
import dev.movingcastle.castlelib.rig.anim.SliceSwap;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The combat slice's drawing (part 2), client: pose to pose. Two things per player holding a posture weapon whose kind has a
 * {@link SliceSet} ({@code rig/slice/<kind>.json}; the sword and the mace):
 * <ul>
 *   <li>the posture layer: the pose of the posture the {@code castlelib:posture} signal last carried for this player (carry: the stored carry pose where {@link #carryHeld}, else
 *   nothing), as a held one-pose clip started by the state watcher ({@link AnimStateRows#watch}), re-started like the draft guard
 *   was when a blow took its groups and gave them back;</li>
 *   <li>a blow: the {@code castlelib:strike} signal with the posture-blow flag ({@link PostureBlows}) becomes one clip, start posture to
 *   the blow's contact pose, reached by the hand exactly at the signal's duration (W), then to the end posture when the recovery ends
 *   ({@code recover_after} of the table every client has). The engine's smooth handover carries it between clips.</li>
 * </ul>
 * For these kinds the draft {@code combat/<kind>/guard} state row no longer plays ({@link #skipsDraft}); the other draft rows (crit,
 * smash, the mace's raise) have no slice pose and play as before. Built clips are code clips with a generation in their id (a
 * reload makes new ones). Client thread only; an idle pack pays nothing (the maps are empty until a posture signal arrives).
 * PROVISIONAL(combat-slice).
 */
public final class SliceDraw {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static volatile Map<String, SliceSet> sets = Map.of();
    private static int generation;
    private static final Map<String, ResourceLocation> CLIPS = new HashMap<>();
    private static final Int2ObjectOpenHashMap<Posture> POSTURE = new Int2ObjectOpenHashMap<>();
    private static final Int2ObjectOpenHashMap<Active> ACTIVE = new Int2ObjectOpenHashMap<>();
    private static final Int2LongOpenHashMap BLOW_END = new Int2LongOpenHashMap();
    /**
     * PROVISIONAL(combat-slice-ease-groups): the proposed ease set (body and legs on the smooth curve) is drawn only after
     * {@code /castlelib anim sliceease smooth}, a session switch for the harness; off at every start, never read from a file or option.
     */
    private static volatile boolean proposedEase;

    public static void setProposedEase(boolean on) {
        proposedEase = on;
    }

    public static boolean proposedEase() {
        return proposedEase;
    }

    private static int hintEntity = -1;
    private static Posture hint;

    /** PROVISIONAL(combat-slice): a player "stands" once its horizontal move per tick has stayed under this (blocks, squared) for {@link #STILL_TICKS}; any more is "movement starts" at once. */
    static final double STILL_SPEED_SQ = 1.0e-4;
    static final int STILL_TICKS = 2;

    private static final class Active {
        final LivingEntity entity;
        ResourceLocation clip;
        boolean started;
        int still = STILL_TICKS;
        boolean left; // the hand the clip was started for (PROVISIONAL(posture-swap-arm-rows))

        Active(LivingEntity entity) {
            this.entity = entity;
        }
    }

    /** True when a tick's horizontal displacement counts as standing still (pure; the locomotion read of the idle stance). */
    public static boolean isStill(double dx, double dz) {
        return dx * dx + dz * dz < STILL_SPEED_SQ;
    }

    /**
     * Whether the slice poses are being drawn on this entity's main arm now (a raised posture is held, or a blow's clip is still
     * running): the c80 own arm then hangs from the body's shoulder ({@code AnimOwnArmDraw}, USER decisions.md:1091). Pure.
     */
    public static boolean drawingPose(int entityId, long gameTime) {
        return postureOf(entityId) != Posture.CARRY || BLOW_END.get(entityId) > gameTime;
    }

    /** As above when the caller knows whether the posture it holds is shown now ({@link #shown}): a shown posture or a running blow. Pure. */
    public static boolean drawingPose(int entityId, long gameTime, boolean postureShown) {
        return postureShown || BLOW_END.get(entityId) > gameTime;
    }

    /**
     * Whether posture {@code p} is drawn now (pure). The carry: where {@link #carryHeld} allows; it does NOT give way to vanilla's swing at a block
     * (USER 2026-12-11: "B [hold the carry] ... Swords and maces dont mine blocks at all to begin with"; tools get their own animations later);
     * sprinting keeps it (USER 2026-12-11: "Sprinting should use the held carry"). A raised posture (high, low, point): everywhere
     * except not upright on foot, sleeping, gliding or swimming; riding keeps it. DECIDED(combat-slice-gates), USER 2026-12-11 (relayed by the combat chief).
     */
    public static boolean shown(Posture p, boolean player, boolean onFootUpright, boolean riding, boolean sleeping, boolean gliding, boolean swimming,
                                boolean spinning, boolean usingMainHand) {
        if (!player) return false;
        if (p == Posture.CARRY) {
            return carryHeld(true, onFootUpright, riding, sleeping, gliding, swimming, spinning, usingMainHand);
        }
        return onFootUpright && !sleeping && !gliding && !swimming;
    }

    /** {@link #shown} for an entity and the posture on record for it. */
    public static boolean shown(LivingEntity e, Posture p) {
        net.minecraft.world.entity.Pose pose = e.getPose();
        return shown(p, e instanceof net.minecraft.world.entity.player.Player,
                pose == net.minecraft.world.entity.Pose.STANDING || pose == net.minecraft.world.entity.Pose.CROUCHING,
                e.isPassenger(), e.isSleeping(), e.isFallFlying(), e.isVisuallySwimming(), e.isAutoSpinAttack(),
                e.isUsingItem() && e.getUsedItemHand() == net.minecraft.world.InteractionHand.MAIN_HAND);
    }

    /**
     * Whether the stored carry pose is held as a posture (USER card 2026-12-11, "Hold the dropped-elbow carry"; PROVISIONAL(combat-slice-carry)):
     * a player on foot, standing or crouching, not riding, sleeping, gliding, swimming or spin-attacking, and not using the main-hand item.
     * Anywhere else the arm is vanilla's (or another clip's), as before. Pure.
     */
    public static boolean carryHeld(boolean player, boolean onFootUpright, boolean riding, boolean sleeping, boolean gliding, boolean swimming,
                                    boolean spinning, boolean usingMainHand) {
        return player && onFootUpright && !riding && !sleeping && !gliding && !swimming && !spinning && !usingMainHand;
    }

    /** {@link #carryHeld} for an entity. */
    public static boolean carryHeld(LivingEntity e) {
        net.minecraft.world.entity.Pose pose = e.getPose();
        return carryHeld(e instanceof net.minecraft.world.entity.player.Player,
                pose == net.minecraft.world.entity.Pose.STANDING || pose == net.minecraft.world.entity.Pose.CROUCHING,
                e.isPassenger(), e.isSleeping(), e.isFallFlying(), e.isVisuallySwimming(), e.isAutoSpinAttack(),
                e.isUsingItem() && e.getUsedItemHand() == net.minecraft.world.InteractionHand.MAIN_HAND);
    }

    /** The c80 arm hangs from the body's shoulder (not vanilla's first-person place) for a posed class or while a slice pose plays. Pure. */
    public static boolean usesBodyFrame(boolean carryPosed, boolean slicePlaying) {
        return carryPosed || slicePlaying;
    }

    /** As {@link #drawingPose} for a hand: the main hand of a player holding a slice weapon. */
    public static boolean drawing(LivingEntity e, net.minecraft.world.InteractionHand hand) {
        if (hand != net.minecraft.world.InteractionHand.MAIN_HAND || sets.isEmpty()) return false;
        SliceSet set = set(MovesetKinds.kindOf(e.getMainHandItem()));
        if (set == null) return false;
        Posture p = postureOf(e.getId());
        return drawingPose(e.getId(), e.level().getGameTime(), set.poseOfPosture(p.id()) != null && shown(e, p));
    }

    /**
     * True when a slice pose on this entity can move its head now: a blow's clip is running, or the posture shown has rows on the body or leg joints
     * ({@link SliceSet#movesHead}); the held carry (arm rows only) does not. The own camera's pose pass is gated on it (RigHeadEyeRecord).
     */
    public static boolean movesHead(LivingEntity e) {
        if (sets.isEmpty()) return false;
        SliceSet set = set(MovesetKinds.kindOf(e.getMainHandItem()));
        if (set == null) return false;
        if (BLOW_END.get(e.getId()) > e.level().getGameTime()) return true;
        Posture p = postureOf(e.getId());
        String pose = set.poseOfPosture(p.id());
        return pose != null && set.movesHead(pose) && shown(e, p);
    }

    /** True for the id of a clip this class made (posture and blow clips): their head motion is {@link #movesHead}'s, not the generic check's. */
    public static boolean isSliceClip(ResourceLocation id) {
        return id.getNamespace().equals("castlelib") && id.getPath().startsWith("slice/g");
    }

    private SliceDraw() {
    }

    // ---- data ----

    public static SliceSet set(@Nullable String kind) {
        return kind == null ? null : sets.get(kind);
    }

    /** Test hook: installs the sets as a reload would. */
    public static void install(Map<String, SliceSet> next) {
        sets = Map.copyOf(next);
        refresh();
    }

    /** The clips are rebuilt (new generation): the slice poses or the head keys changed. */
    static void refresh() {
        generation++;
        CLIPS.clear();
        SliceLive.clearBindings();
        stopAll();
    }

    /** True when {@code clip} is the draft guard state clip of a kind the slice draws: it must not start. */
    public static boolean skipsDraft(@Nullable ResourceLocation clip, @Nullable String kind) {
        if (kind == null || clip == null || sets.isEmpty() || !sets.containsKey(kind)) return false;
        return "castlelib".equals(clip.getNamespace()) && clip.getPath().equals("combat/" + kind + "/guard");
    }

    // ---- the posture a player holds (the signal) ----

    /** A {@code castlelib:posture} entry for an entity: {@code duration} 0 is a release (carry). */
    public static void notePosture(int entityId, int arg, int duration) {
        Posture[] all = Posture.values();
        Posture p = duration == 0 || arg < 0 || arg >= all.length ? Posture.CARRY : all[arg];
        if (p == Posture.CARRY) POSTURE.remove(entityId);
        else POSTURE.put(entityId, p);
    }

    public static Posture postureOf(int entityId) {
        Posture p = POSTURE.get(entityId);
        return p == null ? Posture.CARRY : p;
    }

    /** The own client names the posture its next blow starts from (the server's signal for it is a few ticks behind a chained blow). */
    public static void hintFrom(int entityId, Posture from) {
        hintEntity = entityId;
        hint = from;
    }

    // ---- a blow ----

    /**
     * The clip of a posture blow for {@code entity} (strike signal argument {@code arg} with the flag, {@code duration} = W), or null
     * when the slice cannot draw it (no pose file for the kind, no table, a posture or blow without a pose): the caller then falls back
     * to the bindings.
     */
    @Nullable
    public static ResourceLocation blowClip(LivingEntity entity, int arg, int duration) {
        String blow = PostureBlows.blowOf(arg);
        if (blow == null || duration <= 0) return null;
        net.minecraft.world.item.ItemStack stack = entity.getMainHandItem();
        SliceSet set = set(MovesetKinds.kindOf(stack));
        Moveset.Postures table = ClientStrikes.posturesOf(stack);
        if (set == null || table == null) return null;
        Moveset.Blow b = table.blows().get(blow);
        if (b == null) return null;
        Posture from = hintEntity == entity.getId() && hint != null ? hint : postureOf(entity.getId());
        if (hintEntity == entity.getId()) {
            hintEntity = -1;
            hint = null;
        }
        String start = set.poseOfPosture(from.id()), contact = set.contactOf(blow), end = set.poseOfPosture(b.ends().id());
        if (start == null || contact == null || end == null) return null;
        int recover = table.recoverAfter();
        boolean smooth = proposedEase && set.hasProposedEase();
        // the head keys (PROVISIONAL(head-keys-v3)): a blow from a held pose (high, carry) with keys starts from the live blended arm at the click
        boolean live = (from == Posture.HIGH || from == Posture.CARRY) && SliceLive.available(set.kind, from.id());
        String key = set.kind + "/blow/" + blow + "/" + start + "_" + contact + "_" + end + "/" + duration + "_" + recover + (smooth ? "/proposed" : "") + (live ? "/live" : "");
        ResourceLocation id = live
                ? clip(key, () -> set.blowClip(start, contact, end, duration, recover, smooth, true), def -> SliceLive.blowBinding(def, set.kind, from.id(),
                        set.liveRows(start), duration + set.lagArm, AnimClipDef.Ease.valueOf(set.easeOf(0, 0, smooth).toUpperCase(java.util.Locale.ROOT))))
                : clip(key, () -> set.blowClip(start, contact, end, duration, recover, smooth));
        if (id != null && live) SliceLive.captureBlowStart(entity, set.kind, from.id(), id);
        if (id != null) BLOW_END.put(entity.getId(), entity.level().getGameTime() + duration + recover + Math.max(set.lagLegs, Math.max(set.lagBody, set.lagArm)) + 1);
        return id;
    }

    private interface Make {
        JsonObject make();
    }

    @Nullable
    private static ResourceLocation clip(String key, Make make) {
        return clip(key, make, null);
    }

    /** As above; {@code binder} makes the clip's live-row binding ({@link SliceLive}) from the parsed clip. */
    @Nullable
    private static ResourceLocation clip(String key, Make make, @Nullable java.util.function.Function<AnimClipDef, SliceLive.Binding> binder) {
        ResourceLocation id = CLIPS.get(key);
        if (id != null) return id;
        ResourceLocation made = ResourceLocation.fromNamespaceAndPath("castlelib", "slice/g" + generation + "/" + key);
        List<String> warnings = new ArrayList<>();
        try {
            AnimClipDef def = AnimClipDef.parse(make.make(), RigJointsReloader.current(), made.toString(), false, warnings);
            if (def == null) return null;
            AnimClips.register(made, def);
            if (binder != null) SliceLive.bind(made, binder.apply(def));
        } catch (RuntimeException e) {
            LOGGER.warn("[castlelib] slice clip {} cannot be built ({})", made, e.toString());
            return null;
        }
        for (String w : warnings) LOGGER.debug("[castlelib] slice clip {}: {}", made, w);
        CLIPS.put(key, made);
        return made;
    }

    // ---- the posture layer ----

    /**
     * Called by the state watcher once per drawn body and view: the posture clip of this player now (none for carry, another kind of
     * weapon, or a kind without a pose file). Starts, swaps and stops the held clip like a state row would.
     */
    static void watch(LivingEntity e, @Nullable String kind) {
        Active cur = ACTIVE.get(e.getId());
        ResourceLocation want = null;
        SliceSet set = set(kind);
        if (set != null) {
            Posture p = postureOf(e.getId());
            // the carry is held too (USER card 2026-12-11, "Hold the dropped-elbow carry"), where carryHeld allows; PROVISIONAL(combat-slice-carry)
            // sprinting with the guard down: the sprint clip holds the whole body with the carry in it, the one-pose carry must not also play (DECIDED(sprint-cycle-v1), USER 2026-12-11 "It passes (Recommended)")
            boolean sprintHolds = p == Posture.CARRY && SprintDraw.ownsCarry(e, kind);
            String pose = shown(e, p) && !sprintHolds ? set.poseOfPosture(p.id()) : null; // PROVISIONAL(combat-slice-carry), DECIDED(combat-slice-gates)
            if (pose != null) {
                // idle: the whole passed pose; once movement starts the upper-body clip, the swap hands over smoothly (the engine's inertia)
                if (cur != null) cur.still = isStill(e.getX() - e.xo, e.getZ() - e.zo) ? Math.min(cur.still + 1, STILL_TICKS) : 0;
                boolean standing = cur == null ? isStill(e.getX() - e.xo, e.getZ() - e.zo) : cur.still >= STILL_TICKS;
                // the head keys (PROVISIONAL(head-keys-v3)): the held high and carry take their arm rows from the key grid by the look, live
                boolean live = (p == Posture.HIGH || p == Posture.CARRY) && SliceLive.available(set.kind, p.id());
                String base = set.kind + "/posture/" + pose + (standing ? "/stand" : "/move");
                want = live ? clip(base + "/live", () -> set.postureClip(pose, standing, true), def -> SliceLive.postureBinding(def, set.kind, p.id(), standing))
                        : clip(base, () -> set.postureClip(pose, standing));
            }
        }
        if (want == null) {
            if (cur != null) {
                if (cur.started) AnimPlayer.stop(e, cur.clip);
                // PROVISIONAL(posture-swap-arm-rows): the steer is dropped; inside a running 4-tick set switch the still-fading old playback then steps the blend
                // with its own set again, so the switch runs back toward the old set while both fade (continuous, inertialized)
                SliceLive.noteSwap(e, null, null);
                ACTIVE.remove(e.getId());
            }
            return;
        }
        if (cur == null) {
            cur = new Active(e);
            ACTIVE.put(e.getId(), cur);
        }
        if (want.equals(cur.clip)) {
            if (cur.started && AnimPlayer.reclaimable(e, want) != 0) {
                cur.left = e.getMainArm() == HumanoidArm.LEFT;
                cur.started = AnimPlayer.start(e, want, 0, false, false, true);
            }
            return;
        }
        // PROVISIONAL(posture-swap-arm-rows), until the user sees a walking start on film: only a stand/move swap of one held pose, for one hand, steers the
        // blend by the new set from this frame; and the new one's key rows continue the old one's un-stopped blend-in (its curve, taken before the stop; none
        // when a blow cut the old one: then the engine's own handover)
        boolean left = e.getMainArm() == HumanoidArm.LEFT;
        SliceLive.Binding oldB = cur.clip != null && cur.started ? SliceLive.bindingOf(cur.clip) : null, newB = SliceLive.bindingOf(want);
        boolean swap = oldB != null && newB != null && SliceSwap.isStandMoveSwap(true, true, oldB.blow(), newB.blow(), oldB.poseKey(), newB.poseKey(), cur.left, left);
        SliceLive.noteSwap(e, swap ? newB : null, swap ? AnimPlayer.keyCurve(e, cur.clip) : null);
        if (cur.clip != null && cur.started) AnimPlayer.stop(e, cur.clip);
        cur.clip = want;
        cur.left = left;
        cur.started = AnimPlayer.start(e, want, 0, false, false, true);
        if (!cur.started) SliceLive.noteSwap(e, null, null);
    }

    private static void stopAll() {
        for (Active a : ACTIVE.values()) {
            if (a.started && a.clip != null) AnimPlayer.stop(a.entity, a.clip);
        }
        ACTIVE.clear();
    }

    /** An entity left the level or the player logged out. */
    static void forget(int entityId) {
        POSTURE.remove(entityId);
        BLOW_END.remove(entityId);
        SliceLive.forget(entityId);
        Active a = ACTIVE.remove(entityId);
        if (a != null && a.started && a.clip != null) AnimPlayer.stop(a.entity, a.clip);
    }

    static void clear() {
        SliceLive.clear();
        POSTURE.clear();
        BLOW_END.clear();
        stopAll();
        hintEntity = -1;
        hint = null;
    }

    /** Players with a posture on record (tests). */
    public static int tracked() {
        return POSTURE.size();
    }

    // ---- reload ----

    /** Reload listener for {@code assets/*}{@code /rig/slice/<kind>.json}; registered after the joints and the clips. */
    public static final class Reloader extends SimplePreparableReloadListener<Map<String, SliceSet>> {
        private static final FileToIdConverter FILES = FileToIdConverter.json("rig/slice");

        @Override
        protected Map<String, SliceSet> prepare(ResourceManager manager, ProfilerFiller profiler) {
            Map<String, SliceSet> out = new HashMap<>();
            for (Map.Entry<ResourceLocation, Resource> en : FILES.listMatchingResources(manager).entrySet()) {
                try (Reader reader = en.getValue().openAsReader()) {
                    SliceSet s = SliceSet.parse(JsonParser.parseReader(reader).getAsJsonObject());
                    out.put(s.kind, s);
                } catch (Exception ex) {
                    LOGGER.warn("[castlelib] slice poses {} skipped ({})", en.getKey(), ex.toString());
                }
            }
            return out;
        }

        @Override
        protected void apply(Map<String, SliceSet> next, ResourceManager manager, ProfilerFiller profiler) {
            install(next);
            LOGGER.info("[castlelib] combat slice poses: {} kinds", next.size());
        }
    }
}
