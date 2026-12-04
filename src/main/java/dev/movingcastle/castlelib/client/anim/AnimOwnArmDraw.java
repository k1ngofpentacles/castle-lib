package dev.movingcastle.castlelib.client.anim;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.rig.RigHandFov;
import dev.movingcastle.castlelib.client.rig.RigHandFovEvents;
import dev.movingcastle.castlelib.client.rig.RigOwnArm;
import dev.movingcastle.castlelib.rig.anim.AnimBodyView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;

/**
 * lq-406b, PROVISIONAL(fp-body-fov): with {@code own_body_view = c80} the player's own arm (skin and sleeve, the model
 * {@code PlayerRenderer.renderRightHand} / {@code renderLeftHand} draw) is drawn with the held item, so the item's grip never shows
 * without a hand (USER decisions.md:785). Vanilla draws an arm beside an item only for maps ({@code renderMapHand}); this follows it.
 *
 * <p>Called by {@code ItemInHandRendererHandMixin.castlelib$heldTrack}, just before {@code renderItem}, so the pose stack already holds
 * the item's anchor frame with equip, swing, bob, the c80 forward set, a {@code c_place} placement and the clip's offsets: the arm moves
 * as one with the item. The grip ({@code c_grip}, {@link RigHandFovEvents#gripFor}) is {@link RigOwnArm}'s offset from that anchor.
 * today and squeeze: one volatile enum read, nothing drawn. Client thread only; the one scratch matrix is reused.
 */
public final class AnimOwnArmDraw {
    private static final Matrix4f CHAIN = new Matrix4f();

    private AnimOwnArmDraw() {
    }

    public static void draw(AbstractClientPlayer player, InteractionHand hand, ItemStack stack, PoseStack pose, MultiBufferSource buffers, int light) {
        if (!RigOwnArm.drawsArm(AnimBodyView.ownView(), stack.isEmpty()) || player.isInvisible()) return;
        HumanoidArm arm = hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
        boolean right = arm == HumanoidArm.RIGHT;
        RigHandFov.Grip grip = RigHandFovEvents.gripFor(stack);
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        // lq-406d: an entry that moves the item moves its frame for good (the item draws right after this call, in the moved frame; the arm
        // follows it). CastTip / ShieldFace recorded the unmoved frame before this call: the shipped wand and shield entries do not move.
        if (grip.movesItem()) pose.mulPose(RigOwnArm.itemFrame(CHAIN, right ? 1 : -1, grip));
        pose.pushPose();
        pose.mulPose(RigOwnArm.chain(CHAIN, right ? 1 : -1, grip));
        if (right) renderer.renderRightHand(pose, buffers, light, player);
        else renderer.renderLeftHand(pose, buffers, light, player);
        pose.popPose();
    }
}
