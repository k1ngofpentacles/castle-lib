package dev.movingcastle.castlelib.client.rig;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * PROVISIONAL(own-view-carry-pose) (lq-406 G5a, USER decisions.md:829, :832): plays the held carry pose ({@link RigOwnCarryTable}) on the
 * own arm in the first-person hand pass, on the same hinge channels the third person's poses write. {@code AnimOwnArmDraw.begin} calls
 * {@link #begin} just before it draws the arm and {@link #end} after the item; in between, the first-person {@link RigPoseEvent} (posted by
 * {@code PlayerRenderer.renderHand}'s {@code setupAnim}) carries this pose into the model. The pose event fires only while a source is
 * active ({@link RigPose#activate}): this one is active only between {@link #begin} and {@link #end} of a hand that holds a posed class, so
 * every other frame, hand and mob costs nothing. The pose is the carry only: not while the hand swings or uses its item, and only with the
 * rig's hinged arm on ({@link RigLayers#active}); otherwise nothing is written and the arm is vanilla's.
 */
@EventBusSubscriber(modid = dev.movingcastle.castlelib.CastleLib.MODID, value = Dist.CLIENT)
public final class RigOwnCarryPose {
    private static final Object SOURCE = new Object();
    private static RigOwnCarry.Row[] current;
    private static boolean active;
    /** lq-440g: the ground probe's request for the hand being drawn, and which arm it is (set in {@link #begin}, cleared in {@link #end}). */
    private static dev.movingcastle.castlelib.rig.CarryGroundMath.Request ground = dev.movingcastle.castlelib.rig.CarryGroundMath.Request.NONE;
    private static boolean groundLeft;

    private RigOwnCarryPose() {
    }

    /** True when this hand's stack is carried with a pose: the hand does not swing (the main hand) or use. Pure on its inputs. */
    public static boolean carrying(boolean swinging, boolean usingThisHand) {
        return !swinging && !usingThisHand;
    }

    /**
     * PROVISIONAL(trident-carry-pose) (lq-406 G2c): the third person's gate, the same as {@link #carrying} for one hand: the stack is in a hand that is
     * neither swinging nor using it (a used trident keeps vanilla's raised throw pose). Pure on its inputs.
     */
    public static boolean carryingThird(boolean swingingThisHand, boolean usingThisHand) {
        return carrying(swingingThisHand, usingThisHand);
    }

    /**
     * G2d: vanilla's {@code HumanoidModel.setupAnim} arm swing term (xRot, radians): right {@code cos(ls*0.6662+pi)}, left {@code cos(ls*0.6662)}, times
     * {@code amount}, divided by {@code f} (floored at 1 as vanilla). Pure.
     */
    public static float walkSwing(float limbSwing, float amount, boolean rightArm, float f) {
        if (f < 1F) f = 1F;
        return net.minecraft.util.Mth.cos(limbSwing * 0.6662F + (rightArm ? (float) Math.PI : 0F)) * 2F * amount * 0.5F / f;
    }

    /** G2d: vanilla's {@code AnimationUtils.bobModelPart} xRot term (right +1, left -1). Pure. */
    public static float bobX(float age, boolean rightArm) {
        return (rightArm ? 1F : -1F) * net.minecraft.util.Mth.sin(age * 0.067F) * 0.05F;
    }

    /** G2d: vanilla's {@code bobModelPart} zRot term. Pure. */
    public static float bobZ(float age, boolean rightArm) {
        return (rightArm ? 1F : -1F) * (net.minecraft.util.Mth.cos(age * 0.09F) * 0.05F + 0.05F);
    }

    /** G2d: only the plain arm poses carry the rest pose; a bow, crossbow, throw, block, spyglass, horn or brush pose is the model's own raise. */
    public static boolean restArmPose(Enum<?> pose) {
        String n = pose.name();
        return n.equals("EMPTY") || n.equals("ITEM");
    }

    /**
     * Round 2, R4: true while {@link #begin} has set a carry pose for this arm (right or left) and {@link #end} has not yet cleared it: the own-view decision, made
     * before the hand pass's {@code setupAnim} posts the pose event, so the base pass (HIGHEST) reads the same decision the set writer below (HIGH) acts on.
     */
    public static boolean carryingArm(boolean right) {
        return current != null && groundLeft == !right;
    }

    /** lq-440 part D: true when {@link #begin} would write a carry pose for this hand's stack (no side effect). */
    public static boolean posed(AbstractClientPlayer player, InteractionHand hand, ItemStack stack) {
        if (stack.isEmpty()) return false;
        RigOwnCarryTable.Carry carry = RigOwnCarryTable.carryFor(stack);
        return carry != null && RigLayers.active()
                && carrying(hand == InteractionHand.MAIN_HAND && player.swinging, player.isUsingItem() && player.getUsedItemHand() == hand);
    }

    /** Before the own arm is drawn for {@code hand}: sets the pose for this arm, or clears it. Returns the pose that will be written, or null. */
    public static RigOwnCarryTable.Solved begin(AbstractClientPlayer player, InteractionHand hand, ItemStack stack, boolean rightArm) {
        RigOwnCarryTable.Carry carry = RigOwnCarryTable.carryFor(stack);
        RigOwnCarryTable.Solved solved = null;
        if (carry != null && RigLayers.active()
                && carrying(hand == InteractionHand.MAIN_HAND && player.swinging, player.isUsingItem() && player.getUsedItemHand() == hand)) {
            solved = carry.forArm(!rightArm);
        }
        if (solved == null) {
            end();
            return null;
        }
        current = solved.rows();
        // through Object: passing AbstractClientPlayer where a LivingEntity is wanted makes the verifier load the client class, which the server-side tests cannot
        Object carrier = player;
        ground = CarryGroundProbe.request((net.minecraft.world.entity.LivingEntity) carrier, stack, hand, net.minecraft.client.Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
        groundLeft = !rightArm;
        if (!active) {
            active = true;
            RigPose.activate(SOURCE);
        }
        return solved;
    }

    /**
     * F1 (triage 0.9.3): runs {@code body} (the own arm's draw after {@link #begin}); if it throws, the pose is ended, {@code undo} runs
     * (the caller's pose-stack pop) and the exception is rethrown, so no stale rows or pushed pose outlive a failed draw. Nothing thrown: no effect.
     */
    public static void guarded(Runnable body, Runnable undo) {
        try {
            body.run();
        } catch (Throwable t) {
            end();
            undo.run();
            throw t;
        }
    }

    /** F1: true while a carry pose or the pose source is held (test seam: false again after any {@link #end}). */
    public static boolean armed() {
        return current != null || active;
    }

    /** After the item is drawn: nothing is posed and the source is inactive again. */
    public static void end() {
        current = null;
        ground = dev.movingcastle.castlelib.rig.CarryGroundMath.Request.NONE;
        if (active) {
            active = false;
            RigPose.deactivate(SOURCE);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onPose(RigPoseEvent e) {
        RigOwnCarry.Row[] rows = current;
        if (rows == null || !e.firstPerson()) return;
        RigOwnCarry.apply(rows, e, ground, groundLeft);
    }
}
