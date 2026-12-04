package dev.movingcastle.castlelib.client.anim;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import dev.movingcastle.castlelib.rig.anim.AnimHandMath;
import dev.movingcastle.castlelib.rig.anim.AnimMask;
import dev.movingcastle.castlelib.rig.anim.AnimStack;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;

/**
 * lq-214 P2b: the held item's offset track ({@code held} in a clip file) read in both views. One track, one sampler
 * ({@link AnimHandMath}, the same as {@code first_person.hand}). Third person: {@code ItemInHandLayerRigMixin}, just before
 * {@code renderItem}. First person: {@code ItemInHandRendererHandMixin}, just before each of vanilla's two {@code renderItem}
 * calls in {@code renderArmWithItem}. Each clip counts by its arm group's weight; a clip whose {@code view} hides that pass is
 * skipped. Idle: one empty-map check, then one stack lookup for an entity that has no clip. Client thread only.
 */
public final class AnimHeldItem {
    private static final float PX = 1F / 16F;
    private static final float[] ACC = new float[AnimHandMath.ACC], TMP = new float[AnimHandMath.ACC];
    private static final Quaternionf Q = new Quaternionf();

    private AnimHeldItem() {
    }

    /** Third person: the offset for the item in {@code arm} of {@code entity}, onto the pose stack in the item frame. */
    public static void applyThirdPerson(LivingEntity entity, HumanoidArm arm, PoseStack pose, float partialTick) {
        apply(entity, arm == entity.getMainArm() ? AnimClipDef.HAND_MAIN : AnimClipDef.HAND_OFF, false, arm == HumanoidArm.LEFT, pose, partialTick);
    }

    /** First person: the offset for the item in {@code hand} of the local player, onto the pose stack in the item frame. */
    public static void applyFirstPerson(LivingEntity player, InteractionHand hand, PoseStack pose, float partialTick) {
        HumanoidArm arm = hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
        apply(player, hand == InteractionHand.MAIN_HAND ? AnimClipDef.HAND_MAIN : AnimClipDef.HAND_OFF, true, arm == HumanoidArm.LEFT, pose, partialTick);
    }

    /** {@code left}: the item is in the left arm; the right-arm keys are mirrored for it (lq-214 P2c, {@link AnimHandMath#mirrorLeft}). */
    private static void apply(LivingEntity entity, int side, boolean firstPerson, boolean left, PoseStack pose, float partialTick) {
        if (!AnimPlayer.anyPlaying()) return;
        AnimStack stack = AnimPlayer.stackOf(entity);
        if (stack == null) return;
        double now = entity.tickCount + partialTick;
        int group = side == AnimClipDef.HAND_MAIN ? AnimMask.G_MAIN_ARM : AnimMask.G_OFF_ARM;
        AnimHandMath.clear(ACC);
        for (AnimClipDef.Layer layer : AnimClipDef.Layer.values()) {
            int count = stack.count(layer);
            for (int i = 0; i < count; i++) {
                AnimStack.Playback p = stack.get(layer, i);
                if (!p.def.hasHeld() || p.def.held(side) == null || !p.def.view().shows(firstPerson)) continue;
                AnimHandMath.accumulate(p.def.held(side), p.clipTime(now), p.weight(group, now), ACC, TMP);
            }
        }
        if (AnimHandMath.isIdentity(ACC)) return;
        if (left) AnimHandMath.mirrorLeft(ACC);
        pose.translate(ACC[0] * PX, ACC[1] * PX, ACC[2] * PX);
        pose.mulPose(Q.set(ACC[3], ACC[4], ACC[5], ACC[6]));
    }
}
