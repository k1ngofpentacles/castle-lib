package dev.movingcastle.castlelib.client.anim;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.cast.CastState;
import dev.movingcastle.castlelib.client.cast.CastPoseDriver;
import dev.movingcastle.castlelib.client.rig.RigHandFov;
import dev.movingcastle.castlelib.client.rig.RigPose;
import dev.movingcastle.castlelib.rig.anim.AnimBodyView;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import dev.movingcastle.castlelib.rig.anim.AnimHandMath;
import dev.movingcastle.castlelib.rig.anim.AnimMask;
import dev.movingcastle.castlelib.rig.anim.AnimStack;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import org.joml.Quaternionf;

/**
 * lq-214 P2: the first-person hand offsets and {@code first_person.hide} of the local player's playing clips. The mixin
 * {@code ItemInHandRendererHandMixin} calls {@link #apply} just after {@code renderArmWithItem}'s {@code pushPose} (inside that
 * hand's push and pop, before vanilla's own arm transform) and {@link #hidden} at its head. The arithmetic is
 * {@link AnimHandMath}. Idle: one volatile boolean ({@link #armed}), cleared when a scan finds no playing clip with a hand track
 * or a hide list. Client thread only.
 */
public final class AnimFirstPersonHand {
    private static final float PX = 1F / 16F;
    /** hide applies from this arm-group weight up. */
    static final double HIDE_WEIGHT = 0.5;

    private static volatile boolean armed;
    private static final float[] ACC = new float[AnimHandMath.ACC], TMP = new float[AnimHandMath.ACC];
    private static final Quaternionf Q = new Quaternionf();

    private AnimFirstPersonHand() {
    }

    /** Called by {@code AnimPlayer.start} for the local player. */
    static void arm(AnimClipDef def) {
        AnimClipDef.FirstPerson fp = def.firstPerson();
        if (fp != null && (fp.main() != null || fp.off() != null || fp.hide() != 0)) armed = true;
    }

    public static boolean armed() {
        return armed;
    }

    private static int group(int side) {
        return side == AnimClipDef.HAND_MAIN ? AnimMask.G_MAIN_ARM : AnimMask.G_OFF_ARM;
    }

    /** The mixin's call after {@code pushPose}: this hand's offset onto the pose stack. */
    public static void apply(PoseStack pose, InteractionHand hand, float partialTick) {
        if (!armed) return;
        Player player = scan(partialTick);
        if (player == null) return;
        int side = hand == InteractionHand.MAIN_HAND ? AnimClipDef.HAND_MAIN : AnimClipDef.HAND_OFF;
        AnimStack stack = AnimPlayer.stackOf(player);
        double now = player.tickCount + partialTick;
        AnimHandMath.clear(ACC);
        for (AnimClipDef.Layer layer : AnimClipDef.Layer.values()) {
            int count = stack.count(layer);
            for (int i = 0; i < count; i++) {
                AnimStack.Playback p = stack.get(layer, i);
                AnimClipDef.FirstPerson fp = p.def.firstPerson();
                if (fp == null || fp.hand(side) == null || !p.def.view().shows(true)) continue;
                AnimHandMath.accumulate(fp.hand(side), p.clipTime(now), p.weight(group(side), now), ACC, TMP);
            }
        }
        if (AnimHandMath.isIdentity(ACC)) return;
        // lq-214 P2c: keys are authored for the right arm; the left arm (a left-hander's main hand, a right-hander's off hand) mirrors them
        if ((side == AnimClipDef.HAND_MAIN ? player.getMainArm() : player.getMainArm().getOpposite()) == net.minecraft.world.entity.HumanoidArm.LEFT) {
            AnimHandMath.mirrorLeft(ACC);
        }
        pose.translate(ACC[0] * PX, ACC[1] * PX, ACC[2] * PX);
        pose.mulPose(Q.set(ACC[3], ACC[4], ACC[5], ACC[6]));
    }

    private static final double[] DELTA = new double[3];

    /**
     * lq-379, PROVISIONAL(fp-body-fov): the {@code c80} own body view's arm placement, called by the mixin just after {@code pushPose},
     * before {@link #apply}. Nothing with {@code today} or {@code squeeze} (one volatile read). The pose stack's axes here are the view's
     * (the hand pass puts {@code R} in the model-view matrix and {@code R^-1} on the stack; GameRenderer :935-937). The arms are set
     * forward by {@link AnimBodyView#C_EYE_BACK_PX} (C's eye sits that far behind the camera). The casting hand, when {@code c_place}
     * has an entry for the cast's kind, is moved from vanilla's rest anchor to the sketch's screen place instead (the forward set is
     * part of that move). Everything the hand draws then follows, the wand and the tip conversion ({@code CastTip.recordFirstPerson}) too.
     */
    public static void applyBodyView(PoseStack pose, Player player, InteractionHand hand) {
        if (AnimBodyView.ownView() != AnimBodyView.OwnView.C80) return;
        net.minecraft.world.entity.HumanoidArm arm = hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
        CastState st = CastPoseDriver.state(player);
        RigHandFov.Placement place = st != null && st.hand() == hand ? RigPose.castPlacement(st.kind()) : null;
        double fov = RigPose.lastHandFov();
        if (place != null && fov > 0.0) {
            var window = Minecraft.getInstance().getWindow();
            double aspect = window.getHeight() > 0 ? (double) window.getWidth() / window.getHeight() : 16.0 / 9.0;
            AnimBodyView.handPlacementDelta(place.right(), place.down(), place.depth(), fov, aspect,
                    arm == net.minecraft.world.entity.HumanoidArm.RIGHT ? 1 : -1, DELTA);
            pose.translate(DELTA[0], DELTA[1], DELTA[2]);
        } else { // part A2: a slice posture or blow takes the forward set too: it is the passed panels' camera 3 px behind the eye (AnimOwnArmDraw.begin)
            pose.translate(0.0, 0.0, -AnimBodyView.armsForwardBlocks());
        }
    }

    /** The mixin's call at the head of {@code renderArmWithItem}: true when a playing clip hides this hand (arm group weight 0.5 or more). */
    public static boolean hidden(InteractionHand hand, float partialTick) {
        if (!armed) return false;
        Player player = scan(partialTick);
        if (player == null) return false;
        int side = hand == InteractionHand.MAIN_HAND ? AnimClipDef.HAND_MAIN : AnimClipDef.HAND_OFF;
        AnimStack stack = AnimPlayer.stackOf(player);
        double now = player.tickCount + partialTick;
        for (AnimClipDef.Layer layer : AnimClipDef.Layer.values()) {
            int count = stack.count(layer);
            for (int i = 0; i < count; i++) {
                AnimStack.Playback p = stack.get(layer, i);
                AnimClipDef.FirstPerson fp = p.def.firstPerson();
                if (fp == null || !fp.hides(side) || !p.def.view().shows(true)) continue;
                if (p.weight(group(side), now) >= HIDE_WEIGHT) return true;
            }
        }
        return false;
    }

    /** The local player when something is still playing that this class reads; else disarms and returns null. */
    private static Player scan(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null) return null;
        AnimStack stack = AnimPlayer.stackOf(player);
        if (stack == null) {
            armed = false;
            return null;
        }
        for (AnimClipDef.Layer layer : AnimClipDef.Layer.values()) {
            int count = stack.count(layer);
            for (int i = 0; i < count; i++) {
                AnimClipDef.FirstPerson fp = stack.get(layer, i).def.firstPerson();
                if (fp != null && (fp.main() != null || fp.off() != null || fp.hide() != 0)) return player;
            }
        }
        armed = false;
        return null;
    }
}
