package dev.movingcastle.castlelib.client.cast;

import com.leclowndu93150.thaumaturge.client.model.WandItemSpecialRenderer;
import com.leclowndu93150.thaumaturge.content.wands.ItemWand;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.rig.RigPoses;
import dev.movingcastle.castlelib.rig.RigAim;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * lq-197 part 2: while a pose with {@code "item": {"aim": true}} plays, the wand in the main arm is turned about the
 * grip so its long axis lies on the look direction (third person). Called from the item-in-hand layer just before the
 * item is drawn, where the pose stack is the hand's frame; the stack is level-space (camera-translated, world aligned),
 * so the world look needs no further turn. Wands only (the long axis comes from the host's own tip height and the
 * model's display transform, as the Bases offhand look found it). Idle cost: one map miss per held item drawn.
 * Render thread only.
 */
public final class CastItemAim {
    private static final PoseStack SCRATCH = new PoseStack();
    private static final Vector3f TIP = new Vector3f(), GRIP = new Vector3f(), LOOK = new Vector3f();
    private static final Quaternionf FRAME = new Quaternionf(), TURN = new Quaternionf(), EASED = new Quaternionf();
    private static final Quaternionf IDENTITY = new Quaternionf();
    private static final Matrix4f DISPLAY = new Matrix4f();
    private static final Vector3f AXIS = new Vector3f();
    /** PROVISIONAL(wand-on-body-phase-2): feeds the host's first-person wand tip from the body's drawn wand; phase 2 moves the wand to the body and makes this the rule. */
    private static final boolean FEED_HOST_FROM_BODY = true;
    private static boolean broken;
    private static float lastAimErrorDeg = -1F, lastAimWeight;
    private static int aimCalls;

    private CastItemAim() {
    }

    /** Debug read (harness): {@code {calls so far, last weight, wand axis to look angle in degrees (-1 before any)}}. */
    public static float[] debugAim() {
        return new float[] {aimCalls, lastAimWeight, lastAimErrorDeg};
    }

    public static void apply(LivingEntity entity, ItemStack stack, HumanoidArm arm, PoseStack pose) {
        // lq-378: a blocking holder's shield face (one isBlocking read per drawn item when not blocking), for the perfect block's ward flash
        if (entity.isBlocking()) dev.movingcastle.castlelib.client.combat.ShieldFace.recordThirdPerson(entity, stack, arm, pose);
        if (broken || !(stack.getItem() instanceof ItemWand)) return;
        dev.movingcastle.castlelib.cast.CastState st = CastPoseDriver.state(entity);
        // one-pass own body part 2 (item 3), part 2b item 4: the feed runs only when the BODY draws the wand in the world pass. Today Thaumaturge's
        // WandHandRenderer cancels the hand event for every wand, so the wand hand is a takeover and the body draws it only on the first frame of a swap
        // (before the takeover is learned); this is then the only frame the feed and the cast poses' body wand run. In that frame the host's own capture runs
        // LATER (the hand pass follows the world pass) and its WandTipTracker.capture is last-write-wins per hand, so the two never fight: the host's wins.
        boolean feed = FEED_HOST_FROM_BODY && entity instanceof net.minecraft.client.player.LocalPlayer && dev.movingcastle.castlelib.client.rig.OwnBodyDraw.worldDrawing();
        if (st == null && !feed) return; // not casting: one map lookup
        net.minecraft.world.InteractionHand hand = arm == entity.getMainArm()
                ? net.minecraft.world.InteractionHand.MAIN_HAND : net.minecraft.world.InteractionHand.OFF_HAND;
        float pt = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        float w = st != null && hand == net.minecraft.world.InteractionHand.MAIN_HAND ? RigPoses.aimWeight(entity, pt) : 0F;
        boolean sample = st != null && st.hand() == hand; // lq-197 part 3: the tip of the wand in the casting hand
        if (w <= 0F && !sample && !feed) return;
        try {
            boolean left = arm == HumanoidArm.LEFT;
            float tipY = WandItemSpecialRenderer.tipModelY(WandItemSpecialRenderer.extract(stack));
            BakedModel model = Minecraft.getInstance().getItemRenderer().getModel(stack, entity.level(), entity, 0);
            ItemDisplayContext context = left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
            SCRATCH.pushPose();
            SCRATCH.setIdentity();
            model.applyTransform(context, SCRATCH, left);
            Matrix4f display = DISPLAY.set(SCRATCH.last().pose());
            // the host draws its wand turned half round x: its point (0, y, 0) is (0, -y, 0) in the display frame
            display.transformPosition(TIP.set(0.0F, -tipY, 0.0F));
            display.transformPosition(GRIP.set(0.0F, -(tipY + 1.0F), 0.0F));
            SCRATCH.popPose();
            if (w > 0F) {
                TIP.sub(GRIP).normalize();
                Vec3 look = entity.getViewVector(pt);
                LOOK.set((float) look.x, (float) look.y, (float) look.z);
                pose.last().normal().getNormalizedRotation(FRAME);
                RigAim.turn(FRAME, TIP, LOOK, TURN);
                pose.mulPose(EASED.set(IDENTITY).slerp(TURN, w));
                // harness read (lq-197 part 4): the wand axis after the turn against the look, degrees, and the weight
                Vector3f axis = AXIS.set(TIP);
                pose.last().normal().transform(axis);
                lastAimErrorDeg = (float) Math.toDegrees(Math.acos(Math.max(-1F, Math.min(1F, axis.normalize().dot(LOOK)))));
                lastAimWeight = w;
                aimCalls++;
            }
            if (sample) CastTip.record(entity, hand, pose, display, tipY);
            if (feed) CastTip.feedHost((net.minecraft.client.player.LocalPlayer) entity, hand, stack, pose, display, tipY);
        } catch (LinkageError changed) {
            broken = true; // the host changed under us: draw as vanilla
        }
    }
}
