package dev.movingcastle.castlelib.client.rig;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.anim.AnimClientConfig;
import dev.movingcastle.castlelib.rig.anim.AnimBodyView;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * lq-440 part D (lq-442), PROVISIONAL(own-body-look-down): in first person with {@code own_body_view = c80}, your own body is drawn in the hand
 * pass from where the body is, not from the view. It is the player renderer's own draw (the model third person shows others, with its
 * {@code setupAnim}, walk, sneak and the carry joints, and the held item through the item-in-hand layer), placed by {@link OwnBodyMath#frame}:
 * the feet's offset from the camera the world pass used, rotated by the camera. The head, hat and every layer but the item in hand are hidden
 * ({@code OwnBodyDrawHooks} in {@code PlayerRendererRigMixin} / {@code LivingEntityRendererRigMixin} / {@code ItemInHandLayerRigMixin}).
 *
 * <p>Arms: a hand that holds a posed carry class ({@link RigOwnCarryPose#posed}) takes the body's arm and item; every other arm is hidden on the body
 * (vanilla's first-person hand, still screen-fixed, draws it, and the body must not draw a second arm or a second item).
 *
 * <p>Sway: the hook runs at the head of {@code renderHandsWithItems}, before vanilla's 0.1 pitch and yaw lag rotations (ItemInHandRenderer :330-333),
 * so the sway never moves the body. The hurt and view bob are already on the stack, as for the world pass, so the body moves with the world.
 * Client thread only.
 */
public final class OwnBodyDraw {
    /** True only while {@link #draw} runs the renderer; the mixins read it. */
    private static boolean drawing;
    private static boolean hideRightArm, hideLeftArm;
    /** True while the draw is only a pose pass (the body is out of the picture): every part hidden. */
    private static boolean poseOnly;
    private static final Matrix4f FRAME = new Matrix4f();

    private OwnBodyDraw() {
    }

    /** True while the body is being drawn (the renderer's parts and layers are being filtered). */
    public static boolean drawing() {
        return drawing;
    }

    /** True when the body's {@code arm} is hidden in this draw (it is not a posed carry arm). */
    public static boolean armHidden(HumanoidArm arm) {
        return arm == HumanoidArm.RIGHT ? hideRightArm : hideLeftArm;
    }

    /** Hides what the first-person body must not show: head, hat, and the arms that are not posed. Called from {@code PlayerRenderer.setModelProperties}. */
    public static void hideParts(PlayerModel<AbstractClientPlayer> m) {
        m.head.visible = false;
        m.hat.visible = false;
        if (poseOnly) { // out of view: the body is posed for the camera's sake, nothing is drawn
            m.body.visible = false;
            m.jacket.visible = false;
            m.rightLeg.visible = false;
            m.leftLeg.visible = false;
            m.rightPants.visible = false;
            m.leftPants.visible = false;
        }
        if (hideRightArm) {
            m.rightArm.visible = false;
            m.rightSleeve.visible = false;
        }
        if (hideLeftArm) {
            m.leftArm.visible = false;
            m.leftSleeve.visible = false;
        }
    }

    /** The conditions of the body draw other than the pitch bound: the switch, the c80 view, first person, the player the camera is on, an upright body. */
    public static boolean wanted(AbstractClientPlayer player) {
        if (!AnimClientConfig.ownBody() || AnimBodyView.ownView() != AnimBodyView.OwnView.C80) return false;
        Minecraft mc = Minecraft.getInstance();
        if (player != mc.player || mc.getCameraEntity() != player || !mc.options.getCameraType().isFirstPerson()) return false;
        if (player.isDeadOrDying() || player.isInvisible() || player.isSpectator() || player.isSleeping() || player.isFallFlying() || player.isVisuallySwimming() || player.isAutoSpinAttack()) return false;
        Pose pose = player.getPose();
        return pose == Pose.STANDING || pose == Pose.CROUCHING;
    }

    /** True when {@code hand}'s own arm and item are the body's, so the view-space arm and vanilla's first-person item draw stay out for it. */
    public static boolean replaces(AbstractClientPlayer player, InteractionHand hand, ItemStack stack) {
        if (!AnimClientConfig.ownBody() || !RigOwnArm.drawsArm(AnimBodyView.ownView(), stack.isEmpty())) return false;
        return OwnBodyMath.armReplaced(wanted(player), RigOwnCarryPose.posed(player, hand, stack));
    }

    /** Draws the body into {@code pose} (the hand pass's stack, before any hand's own transform). Returns at once when it is off or out of view. */
    public static void draw(LocalPlayer player, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        if (!wanted(player)) return;
        boolean posedMain = RigOwnCarryPose.posed(player, InteractionHand.MAIN_HAND, player.getMainHandItem());
        boolean posedOff = RigOwnCarryPose.posed(player, InteractionHand.OFF_HAND, player.getOffhandItem());
        double fov = RigHandFovEvents.lastHandFov();
        boolean inView = OwnBodyMath.maybeInView(player.getViewXRot(partial), Double.isNaN(fov) ? 110.0 : fov, posedMain || posedOff);
        // the camera follows the posed head (RigHeadEyeRecord): out of view the body is still posed (nothing drawn), but only while a clip or a slice
        // pose actually plays on the player; otherwise the camera keeps RigEye's offset (the neck, the lean, the sneak) and nothing is posed (idle costs nothing)
        if (!inView && !(RigPose.firing() && (dev.movingcastle.castlelib.client.anim.SliceDraw.movesHead(player)
                || dev.movingcastle.castlelib.client.anim.AnimPlayer.animatingHead(player)))) return;
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        boolean mainRight = player.getMainArm() == HumanoidArm.RIGHT;
        poseOnly = !inView;
        hideRightArm = poseOnly || !(mainRight ? posedMain : posedOff);
        hideLeftArm = poseOnly || !(mainRight ? posedOff : posedMain);
        Camera cam = mc.gameRenderer.getMainCamera();
        Vec3 cp = cam.getPosition();
        // lq-440 D1c: the body sits EYE_BACK_PX behind where it is (first-person draw only), along its body yaw (the one the renderer uses)
        // the dispatcher adds the renderer's own offset (a crouching player is drawn 2/16 block lower); this draw calls the renderer directly, so it adds it here
        Vec3 off = renderer.getRenderOffset(player, partial);
        OwnBodyMath.frameBack(FRAME, cam.rotation(), Mth.lerp(partial, player.xo, player.getX()) - cp.x + off.x, Mth.lerp(partial, player.yo, player.getY()) - cp.y + off.y,
                Mth.lerp(partial, player.zo, player.getZ()) - cp.z + off.z, Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot),
                dev.movingcastle.castlelib.rig.RigLean.chestTurn(dev.movingcastle.castlelib.rig.RigEye.leanLookDeg(player, partial))
                        * dev.movingcastle.castlelib.rig.RigEye.leanScale(player)); // lq-440 E, canon T4 part A: the offset turns with the leaning chest (its total turn, 30 at 90 down)
        RigHeadEyeRecord.begin(pose.last().pose(), FRAME, off);
        pose.pushPose();
        pose.mulPose(FRAME);
        drawing = true;
        try {
            renderer.render(player, Mth.lerp(partial, player.yRotO, player.getYRot()), partial, pose, buffers, light);
        } finally {
            drawing = false;
            poseOnly = false;
            RigHeadEyeRecord.end();
            pose.popPose();
        }
    }
}
