package dev.movingcastle.castlelib.client.anim;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;

/**
 * The standing idle, client (engine step 6 part A, PROVISIONAL(stand-idle-v1)): while a player stands still on foot, the looping clip
 * {@code rig/clips/locomotion/stand_idle} (written by tools/rig/gen_stand_idle.py from {@code docs/design/stand-idle-v1.1.json}) plays on the
 * locomotion layer, under whatever posture clip is live. It starts at tick 0 (the entry search is a later step) and stops through the engine's
 * inertialized handover when the player moves or a gate fails. The clip's group is {@code castlelib:locomotion}: the master switch and the locomotion
 * switch stop it in the engine's gate. Driven from {@link AnimStateRows#watch} beside {@link SprintDraw#watch}. Client thread only; a body that
 * is not standing still costs one field test per watch.
 */
public final class IdleDraw {
    /** The clip. */
    public static final ResourceLocation CLIP = ResourceLocation.fromNamespaceAndPath("castlelib", "locomotion/stand_idle");

    private static final Int2ObjectOpenHashMap<Active> ACTIVE = new Int2ObjectOpenHashMap<>();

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
     * not riding, sleeping, gliding, swimming, spinning or sprinting, and not using an item in the main hand.
     */
    public static boolean allowed(boolean player, boolean onGround, boolean standingPose, boolean riding, boolean sleeping, boolean gliding,
                                  boolean swimming, boolean spinning, boolean sprinting, boolean usingMainHand) {
        return player && onGround && standingPose && !riding && !sleeping && !gliding && !swimming && !spinning && !sprinting && !usingMainHand;
    }

    private static boolean allowed(LivingEntity e) {
        return allowed(e instanceof net.minecraft.world.entity.player.Player, e.onGround(), e.getPose() == net.minecraft.world.entity.Pose.STANDING,
                e.isPassenger(), e.isSleeping(), e.isFallFlying(), e.isVisuallySwimming(), e.isAutoSpinAttack(), e.isSprinting(),
                e.isUsingItem() && e.getUsedItemHand() == net.minecraft.world.InteractionHand.MAIN_HAND);
    }

    /** Called by the state watcher once per drawn body and view, next to {@link SprintDraw#watch}. Starts and stops the idle clip. */
    static void watch(LivingEntity e) {
        Active cur = ACTIVE.get(e.getId());
        boolean still = SliceDraw.isStill(e.getX() - e.xo, e.getZ() - e.zo);
        if (cur == null) {
            // the common case, a moving or gated body with nothing running: no record
            if (!still || !allowed(e) || AnimClips.get(CLIP) == null) return;
            cur = new Active(e);
            ACTIVE.put(e.getId(), cur);
            cur.still = SliceDraw.STILL_TICKS; // the body was not tracked: it stands once seen still (the slice's rule for a fresh body)
        } else {
            cur.still = still ? Math.min(cur.still + 1, SliceDraw.STILL_TICKS) : 0;
        }
        boolean want = cur.still >= SliceDraw.STILL_TICKS && allowed(e);
        if (!want) {
            if (cur.started) AnimPlayer.stop(e, CLIP);
            ACTIVE.remove(e.getId());
            return;
        }
        if (!cur.started) {
            cur.started = AnimPlayer.start(e, CLIP, 0, false, false, true);
        } else if (AnimPlayer.reclaimable(e, CLIP) != 0) {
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
