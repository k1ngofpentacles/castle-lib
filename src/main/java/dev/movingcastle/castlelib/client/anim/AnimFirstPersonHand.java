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
