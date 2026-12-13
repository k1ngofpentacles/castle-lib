package dev.movingcastle.castlelib.client.anim;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import dev.movingcastle.castlelib.rig.anim.AnimGroups;
import dev.movingcastle.castlelib.rig.anim.AnimStack;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;

/**
 * The standing idle, client (engine step 6, PROVISIONAL(stand-idle-v1), PROVISIONAL(idle-is-the-base)): while a player stands still on foot, the looping BASE clip
 * {@code rig/clips/locomotion/stand_idle} (written by tools/rig/gen_stand_idle.py from {@code docs/design/stand-idle-v1.1.json}) plays on the
 * locomotion layer. It is the base of the standing body: {@code AnimPlayer.onBase} adds its difference from rest before every other pose writer, so vanilla's
 * own pose (a punch, eating, a bow) and every later writer work on top of it. It starts at tick 0 (the entry search is a later step) and stops through the
 * engine's blend out when the player moves or a gate fails. The clip's group is {@code castlelib:locomotion}: the master switch and the locomotion switch stop
 * it in the engine's gate (tested before a start: a refused start leaves no record, no hold, no playback).
 *
 * <p>Covered (PROVISIONAL(idle-covered)): while the entity's stack has a live, not stopped, set-mode playback other than the idle that claims every group the
 * idle claims (a sword or mace posture, the sprint), the idle neither starts nor keeps playing.
 *
 * <p>Cost as built. Per tick and drawn body (view): the decision reads the entity only (a position compare, {@code allowed}); a body that is not standing still
 * costs that compare and one map miss. While the idle plays: one stack scan for the cover (a few playbacks) and one {@code reclaimable} read of the cached claimed
 * mask (no {@code AnimGroups.claimed} over the channels). Per drawn frame the cost is the base pass (AnimPlayer.onBase). Client thread only.
 */
public final class IdleDraw {
    /** The clip. */
    public static final ResourceLocation CLIP = ResourceLocation.fromNamespaceAndPath("castlelib", "locomotion/stand_idle");

    private static final Int2ObjectOpenHashMap<Active> ACTIVE = new Int2ObjectOpenHashMap<>();
    /** The idle's claimed groups, per handedness (0 right-handed, 1 left-handed), made once per clip definition (by identity). */
    private static AnimClipDef claimedDef;
    private static final int[] CLAIMED = new int[2];
    /** The idle's switch group as an id, parsed once per clip definition with {@link #CLAIMED} (the gate test then allocates nothing). */
    private static ResourceLocation groupOf;
    private static AnimClipDef groupDef;

    /** The gate test of the idle's group, with the group id parsed once per clip definition: no allocation per tick. */
    private static boolean gateAllows(AnimClipDef def) {
        if (groupDef != def) {
            groupOf = AnimStack.groupId(def.group());
            groupDef = def;
        }
        return AnimStack.gateAllowsGroup(groupOf);
    }

    private static final class Active {
        final LivingEntity entity;
        boolean started;
        int still;

        Active(LivingEntity entity) {
            this.entity = entity;
        }
    }

    private IdleDraw() {
    }

    /**
     * The gate list (pure, tested), PROVISIONAL(idle-gates), the sprint's {@code choose} list: a player, on the ground, standing pose (not crouching),
     * not riding, sleeping, gliding, swimming, spinning or sprinting. (The main-hand use gate is gone: the idle is a base, an item in use draws on top of it,
     * PROVISIONAL(idle-gates).)
     */
    public static boolean allowed(boolean player, boolean onGround, boolean standingPose, boolean riding, boolean sleeping, boolean gliding,
                                  boolean swimming, boolean spinning, boolean sprinting) {
        return player && onGround && standingPose && !riding && !sleeping && !gliding && !swimming && !spinning && !sprinting;
    }

    private static boolean allowed(LivingEntity e) {
        return allowed(e instanceof net.minecraft.world.entity.player.Player, e.onGround(), e.getPose() == net.minecraft.world.entity.Pose.STANDING,
                e.isPassenger(), e.isSleeping(), e.isFallFlying(), e.isVisuallySwimming(), e.isAutoSpinAttack(), e.isSprinting());
    }

    /**
     * Covered (pure, tested): a playback with claimed groups {@code claimed}, in set mode ({@code set}) and not stopped covers the idle when it claims every group
     * the idle claims ({@code idleClaimed}, not 0).
     */
    public static boolean covers(int claimed, boolean set, boolean stopped, int idleClaimed) {
        return set && !stopped && idleClaimed != 0 && (claimed & idleClaimed) == idleClaimed;
    }

    /** True when the entity's horizontal move this tick counts as standing still (reads the entity only). */
    public static boolean standingStill(LivingEntity e) {
        double dx = e.getX() - e.xo, dz = e.getZ() - e.zo;
        return dx * dx + dz * dz < SliceDraw.STILL_SPEED_SQ;
    }

    /**
     * The decision part (reads only the entity and the count of ticks it has stood still; no client class, so a server-side test can call it with a live entity):
     * true = the idle wanted, false = stop it. The cover is not here (it reads the stack: {@link #watch}).
     */
    public static boolean wants(LivingEntity e, int stillTicks) {
        return stillTicks >= SliceDraw.STILL_TICKS && allowed(e);
    }

    /** The idle's claimed groups for this handedness, from a cache made once per definition. */
    static int claimedOf(AnimClipDef def, boolean leftHanded) {
        if (claimedDef != def) {
            CLAIMED[0] = AnimGroups.claimed(def, false);
            CLAIMED[1] = AnimGroups.claimed(def, true);
            claimedDef = def;
        }
        return CLAIMED[leftHanded ? 1 : 0];
    }

    /** Called by the state watcher once per drawn body and view, next to {@link SprintDraw#watch}. Starts and stops the idle clip (the acting part). */
    static void watch(LivingEntity e) {
        Active cur = ACTIVE.get(e.getId());
        boolean still = standingStill(e);
        AnimClipDef def = null;
        int idleClaimed = 0;
        if (cur == null) {
            // the common case, a moving or gated body with nothing running: no record
            if (!still || !allowed(e)) return;
            def = AnimClips.get(CLIP);
            if (def == null || !gateAllows(def)) return; // a refused start leaves nothing behind
            idleClaimed = claimedOf(def, e.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT);
            if (AnimPlayer.covered(e, idleClaimed)) return; // a whole-body clip plays: the idle does not start
            cur = new Active(e);
            ACTIVE.put(e.getId(), cur);
            cur.still = SliceDraw.STILL_TICKS; // the body was not tracked: it stands once seen still (the slice's rule for a fresh body)
        } else {
            cur.still = still ? Math.min(cur.still + 1, SliceDraw.STILL_TICKS) : 0;
            if (cur.started || cur.still >= SliceDraw.STILL_TICKS) {
                def = AnimClips.get(CLIP);
                if (def != null) idleClaimed = claimedOf(def, e.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT);
            }
        }
        boolean want = wants(e, cur.still) && def != null && !AnimPlayer.covered(e, idleClaimed);
        if (!want) {
            if (cur.started) AnimPlayer.stop(e, CLIP);
            ACTIVE.remove(e.getId());
            return;
        }
        if (!cur.started) {
            if (!gateAllows(def)) { // the switches went off while tracked
                ACTIVE.remove(e.getId());
                return;
            }
            cur.started = AnimPlayer.start(e, CLIP, 0, false, false, true);
            if (!cur.started) ACTIVE.remove(e.getId());
        } else if (AnimPlayer.reclaimable(e, CLIP, idleClaimed) != 0) {
            // a blow or another clip took groups: play again for the groups no newer clip holds now
            cur.started = AnimPlayer.start(e, CLIP, 0, false, false, true);
        }
    }

    /** An entity left the level or the player logged out. */
    static void forget(int entityId) {
        Active a = ACTIVE.remove(entityId);
        if (a != null && a.started) AnimPlayer.stop(a.entity, CLIP);
    }

    static void clear() {
        for (Active a : ACTIVE.values()) {
            if (a.started) AnimPlayer.stop(a.entity, CLIP);
        }
        ACTIVE.clear();
    }

    /** Players with the idle running (tests). */
    public static int tracked() {
        return ACTIVE.size();
    }
}
