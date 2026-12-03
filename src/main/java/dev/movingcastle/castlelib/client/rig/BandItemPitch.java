package dev.movingcastle.castlelib.client.rig;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.movingcastle.castlelib.physiology.BodyBand;
import dev.movingcastle.castlelib.rig.BandPose;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Rig P4c: the "weapon tip down" row of the band offsets, third person. Called from the item-in-hand layer just before the
 * item is drawn (after the layer's own turns, before {@code CastItemAim}, so an aim measures the frame it is given).
 * Gate: a Thaumaturge wand in the main arm while an aim pose has weight ({@code RigPoses.aimWeight} above 0) is not pitched;
 * the aim owns that wand's direction. Idle: one cast and one map lookup per held item drawn.
 */
public final class BandItemPitch {
    /** GUESS: +x about the item's own x axis tips the item down in the layer's frame (derived from vanilla's XP -90 turn); the harness confirms. */
    private static final float SIGN = 1.0F;
    private static final double[] OUT = new double[BandPose.E_SIZE];

    private BandItemPitch() {
    }

    public static void apply(LivingEntity entity, ItemStack stack, HumanoidArm arm, PoseStack pose) {
        if (!(entity instanceof Player) || BodyBand.stamp(entity.getId()) == null) return;
        if (stack.getItem() instanceof com.leclowndu93150.thaumaturge.content.wands.ItemWand && arm == entity.getMainArm()) {
            float pt = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
            if (RigPoses.aimWeight(entity, pt) > 0F) return;
        }
        java.util.Arrays.fill(OUT, 0.0);
        if (!BandPoseModifier.evaluate(entity.getId(), 0.0, System.nanoTime(), OUT)) return;
        float deg = (float) OUT[BandPose.E_ITEM];
        if (deg != 0F) pose.mulPose(Axis.XP.rotationDegrees(SIGN * deg));
    }
}
