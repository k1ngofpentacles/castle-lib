package dev.movingcastle.castlelib.client.anim;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.rig.RigEyeCamera;
import dev.movingcastle.castlelib.client.rig.RigHandFov;
import dev.movingcastle.castlelib.client.rig.RigHandFovEvents;
import dev.movingcastle.castlelib.client.rig.RigHold;
import dev.movingcastle.castlelib.client.rig.RigHoldTable;
import dev.movingcastle.castlelib.client.rig.RigHolds;
import dev.movingcastle.castlelib.client.rig.RigOwnArm;
import dev.movingcastle.castlelib.client.rig.RigOwnCarryPose;
import dev.movingcastle.castlelib.client.rig.RigPose;
import dev.movingcastle.castlelib.rig.anim.AnimBodyView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;

/**
 * lq-406b, PROVISIONAL(fp-body-fov): with {@code own_body_view = c80} the player's own arm (skin and sleeve, the model
 * {@code PlayerRenderer.renderRightHand} / {@code renderLeftHand} draw) is drawn with the held item, so the item's grip never shows
 * without a hand (USER decisions.md:785). Vanilla draws an arm beside an item only for maps ({@code renderMapHand}); this follows it.
 *
 * <p>lq-406 G1a, PROVISIONAL(c80-hand-frame) (USER decisions.md:809 and :811): the order is the third person's, "like the wand". The pose
 * stack arrives at the frame vanilla gives the hand (anchor with equip, swing, bob, the c80 forward set, a {@code c_place} placement and
 * the clip's offsets); {@link #begin} places the arm there ({@link RigOwnArm#chain}, the grip is the arm's pose), draws it with the hinges
 * the first-person {@code setupAnim} left on the player model (see below), then leaves the pose stack at the ITEM's frame: the arm part's
 * frame ({@code translateToHand}, as the third person's {@code ItemInHandLayer}), the hand segment's frame ({@link RigPose#handFrame}:
 * elbow, wrist, forearm twist) and the fixed hold ({@link RigHold#local}). The caller records the tip, draws the item with the
 * {@code THIRD_PERSON_*_HAND} display context and calls {@link #end}. No item transform of its own.
 *
 * <p>Hinge source: {@code PlayerRenderer.renderHand} runs {@code playermodel.setupAnim(player, 0, 0, 0, 0, 0)} (the rig's first-person pose
 * point, {@code PlayerRendererRigMixin}) and draws the arm from the part and hinges that call leaves; {@code RigPart.hinges} stays on the
 * part after the draw, and {@code translateToHand} / {@code RigPose.handFrame} read the same part, so the item rides what the arm drew.
 *
 * <p>today and squeeze: one volatile enum read, nothing drawn. Client thread only; the scratch matrices are reused.
 */
public final class AnimOwnArmDraw {
    private static final Matrix4f CHAIN = new Matrix4f();
    private static final Matrix4f HAND = new Matrix4f();
    private static final Matrix4f LOCAL = new Matrix4f();
    /** Probe only (CASTLELIB_ARMPROBE): the arm part's frame at translateToHand, and the elbow hinge's height below the shoulder pivot (joints.json). */
    private static final Matrix4f ARM_PROBE = new Matrix4f();
    private static final float ELBOW_PX = 4.2F;
    private static boolean lastLeft;

    private AnimOwnArmDraw() {
    }

    /**
     * Draws the own arm and leaves the pose stack (one push deeper) at the held item's frame; false (nothing drawn, nothing pushed) when
     * c80 draws no arm for this hand. Every true must be matched by {@link #end}.
     */
    public static boolean begin(AbstractClientPlayer player, InteractionHand hand, ItemStack stack, PoseStack pose, MultiBufferSource buffers, int light, float partialTick) {
        if (!RigOwnArm.drawsArm(AnimBodyView.ownView(), stack.isEmpty()) || player.isInvisible()) return false;
        HumanoidArm arm = hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
        boolean right = arm == HumanoidArm.RIGHT;
        // lq-406 G3, PROVISIONAL(c80-hand-frame): a hand that holds a blocking shield (ShieldFace.holdsBlocking's test) takes c_grip use:block
        boolean blocking = player.isBlocking() && player.getUsedItemHand() == hand && stack.canPerformAction(net.neoforged.neoforge.common.ItemAbilities.SHIELD_BLOCK);
        RigHandFov.Grip grip = RigHandFovEvents.gripFor(stack, blocking);
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return false;
        pose.pushPose();
        // lq-406 G5a, PROVISIONAL(own-view-carry-pose): a class with a carry pose writes it on the arm's joints during renderHand's setupAnim
        final dev.movingcastle.castlelib.client.rig.RigOwnCarryTable.Solved carryPose;
        try { // F1b (triage 0.9.3.1): a throw inside begin itself (after it set its rows) also ends the pose and pops the push
            carryPose = RigOwnCarryPose.begin(player, hand, stack, right);
        } catch (Throwable t) {
            RigOwnCarryPose.end();
            pose.popPose();
            throw t;
        }
        // lq-406 G5a3 (USER decisions.md:829, :832): a posed class hangs the arm from the BODY's shoulder (no vanilla first-person place under it);
        // the equip drop, c80 forward set, hand clip and the view's bob and sway still apply (they are on the stack). Unposed items: vanilla's place.
        // lq-406 G5c (USER decisions.md:842): the posed arm hangs from the trunk, so it is composed in body space: the look's pitch is undone about the neck pivot
        // lq-440 part A, PROVISIONAL(eye-on-the-neck): with the eye on the neck the pivot is where RigEye's two hinges put it (the camera moves, the arm does not)
        // F1 (triage 0.9.3): a throw from here on ends the carry pose and pops the push before it propagates (no stale rows, no leaked push)
        // combat slice 2c (USER decisions.md:1091): while a slice posture or blow plays on the main arm the passed angles are body values,
        // so the arm hangs from the body's shoulder too (the camera stays at the eye)
        final boolean slice = SliceDraw.drawing(player, hand);
        final boolean bodyFrame = SliceDraw.usesBodyFrame(carryPose != null, slice);
        // combat meshes stage A (user card 2026-12-11, "Match the passed sheets"): while a slice posture or blow plays, the arm is the body's whole:
        // the hand pass draws it after the root and the waist (RigPose.applyFirstPersonBody). The chain is the one the passed own-view panels use:
        // standing neck pivot, shoulder 5 px out, 2 px below it. Part A2 (2026-12-11): the c80 forward set stays, slice or not. The passed panels'
        // camera stands C_EYE_BACK_PX (3 px) behind the standing eye (tools/rig-blender/sword_sheet.py C_EYE_BACK_PX, the same constant as
        // AnimBodyView.C_EYE_BACK_PX), which is this set: taking it off put the High fist 0.19 block nearer the eye than the sheet has it.
        final double forward = AnimBodyView.armsForwardBlocks();
        final Matrix4f probeBase = PROBE && slice ? new Matrix4f(pose.last().pose()) : null;
        RigOwnCarryPose.guarded(() -> {
            pose.mulPose(!bodyFrame ? RigOwnArm.chain(CHAIN, right ? 1 : -1, grip)
                    : RigEyeCamera.applies(player)
                            ? RigOwnArm.bodyChainEye(CHAIN, right ? 1 : -1, player.getViewXRot(partialTick), forward)
                            : RigOwnArm.bodyChain(CHAIN, right ? 1 : -1, player.getViewXRot(partialTick), forward));
            RigPose.setFirstPersonBody(slice);
            if (right) renderer.renderRightHand(pose, buffers, light, player);
            else renderer.renderLeftHand(pose, buffers, light, player);
            RigPose.setFirstPersonBody(false);
            PlayerModel<AbstractClientPlayer> model = renderer.getModel();
            model.translateToHand(arm, pose);
            if (probeBase != null) ARM_PROBE.set(pose.last().pose()); // probe only: the arm part's frame, for the shoulder and elbow points
            lastLeft = !right;
            // lq-406 G1b: the per-item hold's bone (hand, or the forearm for a strapped hold), the hold, then the clip's grip channel
            // lq-406 G5a2: one hold (the holds table) serves both views; a pose carries none
            RigHolds.Hold hold = RigHoldTable.holdFor(stack);
            boolean framed = hold.forearm() ? RigPose.forearmFrame(model, arm, HAND) : RigPose.handFrame(model, arm, HAND);
            pose.mulPose(RigHold.local(LOCAL, framed ? HAND : null, lastLeft, hold.matrix()));
            AnimHeldItem.applyFirstPerson(player, hand, hold, pose, partialTick);
            if (probeBase != null) probe(player, stack, pose, probeBase, partialTick);
        }, () -> {
            RigPose.endFirstPersonBody();
            pose.popPose();
        });
        return true;
    }

    /**
     * Combat meshes stage A part A2 probe (read-only, env {@code CASTLELIB_ARMPROBE} set, slice poses only): the fist and the tip of the held
     * sword or mace as the drawn stack puts them, in view space (blocks, eye at the origin, -z ahead) and in the body's frame of the passed
     * sheets (right, up, forward in blocks from the feet and the body's middle: model x to the left, y down from the neck line, 24 px to the feet,
     * front -z), with the fractions across and down the picture at the hand pass's view of 80 degrees, 16:9. Fist = the item model's grip point,
     * tip = the sheet's tip point. Logs one line per frame; nothing when the variable is unset.
     */
    private static final boolean PROBE = System.getenv("CASTLELIB_ARMPROBE") != null;

    private static void probe(AbstractClientPlayer player, ItemStack stack, PoseStack pose, Matrix4f base, float partialTick) {
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        float gripQ, tipQ;
        if ("minecraft:iron_sword".equals(id)) { gripQ = 1.5F; tipQ = 18.5F; }
        else if ("minecraft:mace".equals(id)) { gripQ = 2F; tipQ = 17F; }
        else return;
        Matrix4f mv = new Matrix4f(com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix());
        Matrix4f toView = new Matrix4f(mv).mul(pose.last().pose());
        Matrix4f modelToView = new Matrix4f(mv).mul(base).mul(CHAIN); // the chain's frame: the entity model's space, y down, front -z
        Matrix4f viewToModel = new Matrix4f(modelToView).invert();
        StringBuilder sb = new StringBuilder("CASTLELIB-ARMPROBE ").append(id).append(" tick ").append(player.tickCount).append(String.format(" pt %.2f", partialTick));
        double t = Math.tan(Math.toRadians(80.0) / 2.0), aspect = 16.0 / 9.0;
        // the shoulder pivot and the elbow on the arm's axis, in translateToHand's frame (slim: the frame sits 0.5 px out; the axis is 1 px in from it,
        // slim or wide); the elbow hinge is ELBOW_PX below the pivot (joints.json elbow hinge_px), where no hinge has moved it yet
        Matrix4f armToView = new Matrix4f(mv).mul(ARM_PROBE);
        float side = lastLeft ? -1F : 1F, slimOut = player.getSkin().model() == net.minecraft.client.resources.PlayerSkin.Model.SLIM ? 0.5F : 0F;
        org.joml.Vector3f[] pts = {new org.joml.Vector3f(-side * slimOut / 16F, 0F, 0F), new org.joml.Vector3f(-side * 1F / 16F, ELBOW_PX / 16F, 0F)};
        for (int i = 0; i < 2; i++) {
            org.joml.Vector3f v = armToView.transformPosition(pts[i]);
            org.joml.Vector3f m = viewToModel.transformPosition(new org.joml.Vector3f(v));
            double d = -v.z;
            sb.append(String.format(" | %s view %.3f %.3f %.3f frac %.2f %.2f body(right up fwd) %.3f %.3f %.3f", i == 0 ? "shoulder" : "elbow", v.x, v.y, v.z,
                    0.5 + 0.5 * v.x / d / (t * aspect), 0.5 - 0.5 * v.y / d / t, -m.x, 1.5F - m.y, -m.z));
        }
        for (int i = 0; i < 2; i++) {
            org.joml.Vector3f v = toView.transformPosition(new org.joml.Vector3f(0F, ((i == 0 ? gripQ : tipQ) - 8F) / 16F, 0F));
            org.joml.Vector3f m = viewToModel.transformPosition(new org.joml.Vector3f(v));
            double d = -v.z;
            sb.append(String.format(" | %s view %.3f %.3f %.3f frac %.2f %.2f body(right up fwd) %.3f %.3f %.3f", i == 0 ? "fist" : "tip", v.x, v.y, v.z,
                    0.5 + 0.5 * v.x / d / (t * aspect), 0.5 - 0.5 * v.y / d / t, -m.x, 1.5F - m.y, -m.z));
        }
        if (Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer pr) sb.append(" || STATE ").append(RigPose.probeState(pr.getModel()));
        com.mojang.logging.LogUtils.getLogger().info(sb.toString());
    }

    /** True when the last {@link #begin} drew the left arm (the item's {@code leftHand} flag and display context). */
    public static boolean left() {
        return lastLeft;
    }

    /** The display context the item is drawn with from {@link #begin}'s frame: the third person's, as the wand. */
    public static ItemDisplayContext context() {
        return lastLeft ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
    }

    public static void end(PoseStack pose) {
        RigOwnCarryPose.end();
        RigPose.endFirstPersonBody(); // puts back the arm the waist follow moved, after the item was drawn on it
        pose.popPose();
    }
}
