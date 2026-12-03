package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.physiology.BodyBand;
import dev.movingcastle.castlelib.rig.BandPose;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import org.joml.Quaternionf;

/**
 * Rig P4c, first person: the band's droop, tremor and item pitch on a held item as pose-stack rotations about the hand
 * (the arm model itself gets the arm offsets through {@link BandPoseModifier}, which also runs in the hand pass). A hand
 * whose event is cancelled (Thaumaturge draws and cancels for its wands) is not touched: this listener runs at LOWEST and
 * does not receive cancelled events, so first person with a wand in hand shows nothing of the band in this step.
 * The event gives no end-of-hand hook, so a rotation is undone at the next hand's event (the main hand comes first);
 * the stack is discarded after the frame. All of this is GUESS and wants the harness (signs, pivot).
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class BandHandEvents {
    /** GUESS: the hand's place in the hand pass (vanilla equip translate is about (0.64, -0.6, -0.72)). */
    private static final float PX = 0.56F, PY = -0.52F, PZ = -0.72F;
    private static final double[] OUT = new double[BandPose.E_SIZE];
    private static final Quaternionf APPLIED = new Quaternionf();
    private static final Quaternionf UNDO = new Quaternionf();
    private static float appliedSide;
    private static boolean applied;

    private BandHandEvents() {
    }

    /** A turn never outlives its frame: the stack is discarded after the hand pass, so a stale flag must not undo. */
    @SubscribeEvent
    public static void onFrame(RenderFrameEvent.Pre event) {
        applied = false;
    }

    /**
     * Undo the previous hand's turn about its own pivot before anyone draws this hand. HIGHEST and receiveCanceled, so
     * it also runs when a host (Thaumaturge's wand renderer) cancels and draws this hand itself.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onRenderHandUndo(RenderHandEvent event) {
        if (!applied) return;
        applied = false;
        var pose = event.getPoseStack();
        pose.translate(appliedSide * PX, PY, PZ);
        pose.mulPose(UNDO.set(APPLIED).conjugate());
        pose.translate(-appliedSide * PX, -PY, -PZ);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderHand(RenderHandEvent event) {
        var pose = event.getPoseStack();
        Minecraft mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || event.getItemStack().isEmpty() || BodyBand.stamp(player.getId()) == null) return;
        double seconds = (player.tickCount + event.getPartialTick()) / 20.0 + (player.getId() & 255) * 0.37;
        java.util.Arrays.fill(OUT, 0.0);
        if (!BandPoseModifier.evaluate(player.getId(), seconds, System.nanoTime(), OUT)) return;
        boolean main = event.getHand() == InteractionHand.MAIN_HAND;
        boolean right = (main ? player.getMainArm() : player.getMainArm().getOpposite()) == HumanoidArm.RIGHT;
        double flex = main ? OUT[BandPose.E_MAIN_FLEX] : OUT[BandPose.E_OFF_FLEX];
        double abd = main ? OUT[BandPose.E_MAIN_ABD] : OUT[BandPose.E_OFF_ABD];
        // GUESS signs: +X rotation lifts what is in front; a droop (negative flexion) and a tip down (positive pitch) lower it
        float x = (float) (flex - OUT[BandPose.E_ITEM] + OUT[BandPose.E_TREMOR]);
        float z = (float) ((right ? -1 : 1) * abd);
        if (x == 0F && z == 0F) return;
        float side = right ? 1F : -1F;
        APPLIED.identity().rotateX((float) Math.toRadians(x)).rotateZ((float) Math.toRadians(z));
        pose.translate(side * PX, PY, PZ);
        pose.mulPose(APPLIED);
        pose.translate(-side * PX, -PY, -PZ);
        appliedSide = side;
        applied = true;
    }
}
