package dev.movingcastle.castlelib.client.anim;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import dev.movingcastle.castlelib.rig.anim.AnimCueMath;
import dev.movingcastle.castlelib.rig.anim.AnimMask;
import dev.movingcastle.castlelib.rig.anim.AnimStack;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

/**
 * Animation batch 0 part D: the first-person eye motion. Sums the {@code first_person.cue} tracks of the local player's playing
 * clips at the current partial tick (each weighted like its clip), clamps the sum again (2 px, 1.5 degrees), scales it by vanilla's
 * Distortion Effects option, and applies it to the pose stack at the RETURN of {@code GameRenderer.bobHurt}, so the world and the
 * hand move together. The arithmetic is {@link AnimCueMath}. Idle: one boolean ({@link #armed}) and the {@code view_cue} switch.
 * Client thread only.
 *
 * <p>Axes (GUESS, not seen in game): push is the eye moving forward, dip the eye moving down, roll a turn of the view about its
 * forward axis; the pose stack is the view transform, so it moves the opposite way (the world toward the eye for a push).
 */
public final class AnimViewCue {
    private static final float PX = 1F / 16F;
    /** PROVISIONAL(no-view-cues), USER 2026-12-11: true = the cue reader is never consulted. */
    private static final boolean VIEW_CUES_OFF = true;

    /** True once a clip with a cue track started on the local player; cleared when a scan finds none playing. */
    private static volatile boolean armed;
    private static final float[] SUM = new float[3];

    private AnimViewCue() {
    }

    /** Called by {@code AnimPlayer.start} for the local player: a clip with cue keys is now playing. */
    static void arm(AnimClipDef def) {
        AnimClipDef.FirstPerson fp = def.firstPerson();
        if (fp != null && !fp.cue().isEmpty()) armed = true;
    }

    public static boolean armed() {
        return armed;
    }

    /** The mixin's one call at the RETURN of {@code bobHurt(PoseStack, float)}: the cue for this frame onto the stack. */
    public static void apply(PoseStack pose, float partialTick) {
        // PROVISIONAL(no-view-cues), USER 2026-12-11 (relayed by the combat chief): "Drop the manual cues entirely in favor of the more formulaic
        // approach": the hand-written first_person.cue tracks (push, dip, roll) no longer move the view in any mode; the view comes from the posed
        // head (RigHeadEyeRecord). The tracks stay in the clip data, parsed and unread. Delete this return to bring them back.
        if (VIEW_CUES_OFF) return;
        if (!armed || !AnimClientConfig.viewCue()) return;
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.getCameraEntity() != player || !mc.options.getCameraType().isFirstPerson()) return;
        AnimStack stack = AnimPlayer.stackOf(player);
        if (stack == null) {
            armed = false;
            return;
        }
        double now = player.tickCount + partialTick;
        float[] sum = SUM;
        sum[0] = sum[1] = sum[2] = 0;
        boolean any = false;
        for (AnimClipDef.Layer layer : AnimClipDef.Layer.values()) {
            int count = stack.count(layer);
            for (int i = 0; i < count; i++) {
                AnimStack.Playback p = stack.get(layer, i);
                AnimClipDef.FirstPerson fp = p.def.firstPerson();
                if (fp == null || fp.cue().isEmpty()) continue;
                any = true;
                if (!p.def.view().shows(true)) continue;
                double w = 0;
                for (int g = 1; g <= AnimMask.G_ROOT; g <<= 1) w = Math.max(w, p.weight(g, now));
                AnimCueMath.accumulate(fp.cue(), p.clipTime(now), w, sum);
            }
        }
        if (!any) {
            armed = false;
            return;
        }
        AnimCueMath.finish(sum, mc.options.screenEffectScale().get());
        if (sum[0] == 0 && sum[1] == 0 && sum[2] == 0) return;
        pose.translate(0, sum[1] * PX, sum[0] * PX);
        pose.mulPose(Axis.ZP.rotationDegrees(sum[2]));
    }
}
