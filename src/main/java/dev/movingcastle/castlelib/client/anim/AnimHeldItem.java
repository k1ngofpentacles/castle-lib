package dev.movingcastle.castlelib.client.anim;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.rig.RigHold;
import dev.movingcastle.castlelib.client.rig.RigHolds;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import dev.movingcastle.castlelib.rig.anim.AnimHandTrack;
import dev.movingcastle.castlelib.rig.anim.AnimHandMath;
import dev.movingcastle.castlelib.rig.anim.AnimMask;
import dev.movingcastle.castlelib.rig.anim.AnimStack;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * lq-406 G1b, PROVISIONAL(c80-hand-frame) (USER decisions.md:809 and :811): the clip grip channel ({@code grip} in a clip file, replacing
 * lq-214 P2b's free item offset {@code held}, which :809 forbids). It is a delta ON the item's hold, not a pose-stack offset of its own: the
 * item slides along the hold's {@code handle} axis ({@code along_px}) and turns in the fist ({@code rot_deg}); nothing else moves it. One
 * track, one sampler ({@link AnimHandMath}; {@code along_px} rides the accumulator's y slot, which {@code mirrorLeft} leaves alone, the
 * rotation's y and z mirror for the left arm as the old track did). Third person: {@code ItemInHandLayerRigMixin}, after the hold, just
 * before {@code renderItem}. First person: {@code AnimOwnArmDraw.begin}, after the hold (c80 only; today and squeeze draw vanilla's
 * item and no grip applies). Each clip counts by its arm group's weight; a clip whose {@code view} hides that pass is skipped. Idle: one
 * empty-map check, then one stack lookup for an entity that has no clip. No allocation per frame; client thread only.
 */
public final class AnimHeldItem {
    private static final float[] ACC = new float[AnimHandMath.ACC], TMP = new float[AnimHandMath.ACC];
    private static final Quaternionf Q = new Quaternionf();
    private static final float[] DBG = new float[3];
    private static final Matrix4f DELTA = new Matrix4f();

    /** Holds already warned per clip (weak: a reload replaces the holds). Allocates only the first time a clip meets a hold. */
    private static final java.util.Map<RigHolds.Hold, java.util.Set<String>> WARNED = new java.util.WeakHashMap<>();

    private AnimHeldItem() {
    }

    /** One named line per clip and hold: a clip slides the grip but the hold names no {@code along_px}, so the slide is clamped to 0. */
    private static void warnNoRange(RigHolds.Hold hold, net.minecraft.resources.ResourceLocation clip, AnimHandTrack track) {
        java.util.Set<String> seen = WARNED.get(hold);
        String id = String.valueOf(clip);
        if (seen != null && seen.contains(id)) return;
        if (seen == null) WARNED.put(hold, seen = new java.util.HashSet<>());
        seen.add(id);
        for (int i = 0; i < track.size(); i++) {
            if (track.pos(i, 1) != 0F) {
                org.slf4j.LoggerFactory.getLogger("castlelib").warn("[castlelib] rig holds: clip {} slides the grip along_px but the hold (grip_px {}) has no along_px range: clamped to 0",
                        id, java.util.Arrays.toString(hold.gripPx()));
                return;
            }
        }
    }

    /** Third person: the grip delta for the item in {@code arm} of {@code entity}, onto the pose stack in the item frame (after the hold). */
    public static void applyThirdPerson(LivingEntity entity, HumanoidArm arm, RigHolds.Hold hold, PoseStack pose, float partialTick) {
        if (delta(entity, arm == entity.getMainArm() ? AnimClipDef.HAND_MAIN : AnimClipDef.HAND_OFF, false, arm == HumanoidArm.LEFT, hold, partialTick)) pose.mulPose(DELTA);
    }

    /**
     * Third person, for the anti-clipping guard: the same grip delta {@link #applyThirdPerson} multiplies, copied into {@code out}; false (out
     * untouched) when no clip moves the grip. Lets the guard measure the item where the clip draws it (hold, then this delta).
     */
    public static boolean gripDeltaThirdPerson(LivingEntity entity, HumanoidArm arm, RigHolds.Hold hold, float partialTick, Matrix4f out) {
        if (!delta(entity, arm == entity.getMainArm() ? AnimClipDef.HAND_MAIN : AnimClipDef.HAND_OFF, false, arm == HumanoidArm.LEFT, hold, partialTick)) return false;
        out.set(DELTA);
        return true;
    }

    /** First person: the grip delta for the item in {@code hand} of the local player, onto the pose stack in the item frame (after the hold). */
    public static void applyFirstPerson(LivingEntity player, InteractionHand hand, RigHolds.Hold hold, PoseStack pose, float partialTick) {
        HumanoidArm arm = hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
        if (delta(player, hand == InteractionHand.MAIN_HAND ? AnimClipDef.HAND_MAIN : AnimClipDef.HAND_OFF, true, arm == HumanoidArm.LEFT, hold, partialTick)) pose.mulPose(DELTA);
    }

    /**
     * The grip delta in {@code out} (the matrix to multiply after the hold) for the clips playing on {@code entity}, false when none moves
     * the grip. {@code left}: the item is in the left arm; the right-arm keys are mirrored for it (lq-214 P2c, {@link AnimHandMath#mirrorLeft}).
     */
    private static boolean delta(LivingEntity entity, int side, boolean firstPerson, boolean left, RigHolds.Hold hold, float partialTick) {
        // the rig debug hooks' grip override (harness probe of the guard): the local player only, the rotation in place of the clips
        if (entity == net.minecraft.client.Minecraft.getInstance().player && dev.movingcastle.castlelib.client.rig.RigDebug.gripOverride(DBG)) {
            AnimHandMath.clear(ACC);
            Q.rotationZYX((float) Math.toRadians(DBG[2]), (float) Math.toRadians(DBG[1]), (float) Math.toRadians(DBG[0]));
            ACC[3] = Q.x;
            ACC[4] = Q.y;
            ACC[5] = Q.z;
            ACC[6] = Q.w;
            if (left) AnimHandMath.mirrorLeft(ACC);
            RigHold.grip(DELTA, hold, 0F, Q.set(ACC[3], ACC[4], ACC[5], ACC[6]));
            return true;
        }
        if (!AnimPlayer.anyPlaying()) return false;
        AnimStack stack = AnimPlayer.stackOf(entity);
        if (stack == null) return false;
        double now = entity.tickCount + partialTick;
        int group = side == AnimClipDef.HAND_MAIN ? AnimMask.G_MAIN_ARM : AnimMask.G_OFF_ARM;
        AnimHandMath.clear(ACC);
        for (AnimClipDef.Layer layer : AnimClipDef.Layer.values()) {
            int count = stack.count(layer);
            for (int i = 0; i < count; i++) {
                AnimStack.Playback p = stack.get(layer, i);
                if (!p.def.hasGrip() || p.def.grip(side) == null || !p.def.view().shows(firstPerson)) continue;
                if (!hold.hasAlong()) warnNoRange(hold, p.id, p.def.grip(side));
                AnimHandMath.accumulate(p.def.grip(side), p.clipTime(now), p.weight(group, now), ACC, TMP);
            }
        }
        if (AnimHandMath.isIdentity(ACC)) return false;
        if (left) AnimHandMath.mirrorLeft(ACC);
        // lq-406 G7 (USER decisions.md:821): the hand never lets go, so the slide stays inside the hold's range (none: 0)
        RigHold.grip(DELTA, hold, hold.clampAlong(ACC[1]), Q.set(ACC[3], ACC[4], ACC[5], ACC[6]));
        return true;
    }
}
