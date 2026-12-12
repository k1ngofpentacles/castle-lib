package dev.movingcastle.castlelib.client.cast;

import com.leclowndu93150.thaumaturge.client.casters.WandTipTracker;
import com.leclowndu93150.thaumaturge.client.model.WandItemSpecialRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.cast.CastState;
import com.leclowndu93150.thaumaturge.content.wands.ItemWand;
import dev.movingcastle.castlelib.client.rig.RigPose;
import dev.movingcastle.castlelib.rig.RigTip;
import dev.movingcastle.castlelib.rig.anim.AnimBodyView;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * lq-197 part 3: where the tip of the wand in a casting hand is, for spell mods that start effects there.
 *
 * <p><b>Third person</b>: sampled from the frame the item-in-hand layer draws the wand in ({@link CastItemAim#apply}, after
 * the aim turn), so it follows every pose, arm swing and body turn; a sample older than {@link #FRESH_MS} (the holder is off
 * screen) is not used. <b>First person</b> (the own player in the first person camera): the host's
 * {@code WandTipTracker.WandSource.tip()} while it answers (fresh by its own rule: this frame or the last, 250 ms), else
 * the estimate of {@link RigTip#firstPersonOffset} from the camera (0.9 ahead, 0.28 to the wand's side, 0.22 down), so an
 * effect never starts at the eye. A first person renderer replaces both through {@link #setFirstPersonSource}.
 *
 * <p>Idle cost: {@code CastPoseDriver.state} is one map lookup (an empty map returns at once). Render thread.
 */
public final class CastTip {
    /** A drawn third person tip older than this (ms) is not used. */
    static final long FRESH_MS = 100L;
    private static final double NEAR_SQR = 16.0;

    /** A first person renderer's own tip (world space), or null to leave it to the host sample and the estimate. */
    @FunctionalInterface
    public interface FirstPersonSource {
        Vec3 tip(LocalPlayer player, InteractionHand hand, float partialTick);
    }

    private static final class Sample {
        double x, y, z;
        long at;
    }

    private static final Map<LivingEntity, Sample[]> SAMPLES = new WeakHashMap<>();
    private static final Vector3f POINT = new Vector3f(), LOOK = new Vector3f(), LEFT = new Vector3f(), UP = new Vector3f();
    private static volatile FirstPersonSource firstPersonSource;
    // lq-214 P2c: the first-person drawn tip (main, off), the hand frame it needs, scratch
    private static final Sample[] fpDrawn = new Sample[2];
    private static final Matrix4f fpFrame0 = new Matrix4f(), fpR = new Matrix4f(), fpBob = new Matrix4f(), fpDisplay = new Matrix4f();
    private static final org.joml.Quaternionf fpQ = new org.joml.Quaternionf();
    private static final PoseStack fpScratch = new PoseStack();
    private static boolean fpFrame0Valid, fpBroken;
    private static boolean hostChanged;

    private CastTip() {
    }

    /**
     * Replaces the first person tip (host sample and estimate) with a renderer's own; null restores them. A source
     * answering null falls through to the host sample, then the estimate.
     */
    public static void setFirstPersonSource(FirstPersonSource source) {
        firstPersonSource = source;
    }

    /**
     * The world position of the tip of the wand {@code entity} holds in {@code hand} while a cast pose plays for it, else
     * null (callers use their own point). Null when: the entity has no cast state, the cast is in the other hand, or (third
     * person) the wand was not drawn in the last 100 ms. Never null in the own first person view while casting in
     * {@code hand}.
     */
    public static Vec3 tip(LivingEntity entity, InteractionHand hand, float partialTick) {
        CastState st = CastPoseDriver.state(entity);
        if (st == null || st.hand() != hand) return null;
        Minecraft mc = Minecraft.getInstance();
        // one-pass own body part 2 (item 4): when the body drew this hand in the world pass, the tip is read off the drawn body as for any holder (the
        // sample CastItemAim recorded), not the hand pass's conversion; a hand the hand pass kept (a mod's takeover) still answers from the first-person path
        if (entity == mc.player && mc.options.getCameraType().isFirstPerson() && !dev.movingcastle.castlelib.client.rig.OwnBodyHands.bodyDrewHand(hand)) {
            return firstPerson((LocalPlayer) entity, hand, partialTick, mc);
        }
        Sample[] pair = SAMPLES.get(entity);
        if (pair == null) return null;
        Sample s = pair[hand == InteractionHand.MAIN_HAND ? 0 : 1];
        return Util.getMillis() - s.at < FRESH_MS ? new Vec3(s.x, s.y, s.z) : null;
    }

    private static Vec3 firstPerson(LocalPlayer player, InteractionHand hand, float partialTick, Minecraft mc) {
        FirstPersonSource custom = firstPersonSource;
        if (custom != null) {
            Vec3 v = custom.tip(player, hand, partialTick);
            if (v != null) return v;
        }
        Sample drawn = fpDrawn[hand == InteractionHand.MAIN_HAND ? 0 : 1];
        if (drawn != null && Util.getMillis() - drawn.at < FRESH_MS) return new Vec3(drawn.x, drawn.y, drawn.z);
        if (!hostChanged) {
            try {
                WandTipTracker.WandSource wand = WandTipTracker.heldWand(player, hand);
                Vec3 v = wand == null ? null : wand.tip();
                if (v != null) return v;
            } catch (LinkageError changed) {
                hostChanged = true;
            }
        }
        Camera cam = mc.gameRenderer.getMainCamera();
        HumanoidArm arm = hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
        Vector3f off = RigTip.firstPersonOffset(LOOK.set(cam.getLookVector()), LEFT.set(cam.getLeftVector()),
                UP.set(cam.getUpVector()), arm == HumanoidArm.RIGHT, POINT);
        Vec3 pos = cam.getPosition();
        return new Vec3(pos.x + off.x, pos.y + off.y, pos.z + off.z);
    }

    /**
     * lq-214 P2c, first person: the hand pass's pose-stack frame at the start of one hand ({@code renderArmWithItem}, just after its
     * {@code pushPose}: {@code R^-1 * bob * sway}, GameRenderer :930-943 and ItemInHandRenderer.renderHandsWithItems), kept for
     * {@link #recordFirstPerson}. Only while that hand is casting (one map lookup otherwise).
     */
    public static void firstPersonHandFrame(LivingEntity player, InteractionHand hand, PoseStack pose) {
        CastState st = CastPoseDriver.state(player);
        if (st == null || st.hand() != hand) return;
        fpFrame0.set(pose.last().pose());
        fpFrame0Valid = true;
    }

    /**
     * lq-214 P2c, first person, USER decisions.md:736: the wand is drawn through the body's own projection, so the tip as drawn is
     * not a place in the world. This takes the drawn tip (the same frame and display transform as the third person sample), and
     * puts it on the world pass's screen position at the same view depth ({@link AnimBodyView#toWorld}, the way vanilla's fishing
     * line converts its first-person hand point, {@code FishingHookRenderer.getPlayerHandPos} :71-80), undoing the bob and sway
     * the hand pass carries. Called just after the held track, before {@code renderItem}. Skips (leaving the host sample and the
     * estimate) when the hand or world FOV was not recorded (policy VANILLA without an override), no hand frame was captured, or
     * the item is not a wand. Only the tip's plumbing: no pose, aim or framing change.
     */
    public static void recordFirstPerson(LocalPlayer player, InteractionHand hand, ItemStack stack, PoseStack pose, float partialTick) {
        recordFirstPerson(player, hand, stack, pose, partialTick, false);
    }

    /**
     * PROVISIONAL(c80-hand-frame): {@code drawnThird} is true when the item is drawn from the hand's frame with the third person's display
     * context (c80's own arm, {@code AnimOwnArmDraw}), so the display transform read here is the third person's, as the item is drawn.
     */
    public static void recordFirstPerson(LocalPlayer player, InteractionHand hand, ItemStack stack, PoseStack pose, float partialTick, boolean drawnThird) {
        if (fpBroken || !fpFrame0Valid || !(stack.getItem() instanceof ItemWand)) return;
        CastState st = CastPoseDriver.state(player);
        if (st == null || st.hand() != hand) return;
        fpFrame0Valid = false;
        double bodyFov = RigPose.lastHandFov(), worldFov = RigPose.lastWorldFov();
        if (!(bodyFov > 0.0) || !(worldFov > 0.0)) return;
        try {
            Minecraft mc = Minecraft.getInstance();
            boolean left = (hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite()) == HumanoidArm.LEFT;
            float tipY = WandItemSpecialRenderer.tipModelY(WandItemSpecialRenderer.extract(stack));
            BakedModel model = mc.getItemRenderer().getModel(stack, player.level(), player, 0);
            fpScratch.pushPose();
            fpScratch.setIdentity();
            model.applyTransform(drawnThird ? (left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND)
                    : (left ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND), fpScratch, left); // PROVISIONAL(c80-hand-frame)
            Matrix4f display = fpDisplay.set(fpScratch.last().pose());
            fpScratch.popPose();
            RigTip.drawnTip(pose.last().pose(), display, tipY, POINT);
            // R: the camera rotation the hand pass is given (GameRenderer :1270 matrix4f1); bob = R * frame0 * sway^-1
            Camera cam = mc.gameRenderer.getMainCamera();
            Matrix4f r = fpR.rotation(cam.rotation().conjugate(fpQ));
            float swayX = (player.getViewXRot(partialTick) - Mth.lerp(partialTick, player.xBobO, player.xBob)) * 0.1F;
            float swayY = (player.getViewYRot(partialTick) - Mth.lerp(partialTick, player.yBobO, player.yBob)) * 0.1F;
            Matrix4f bob = fpBob.set(r).mul(fpFrame0).rotateY(-swayY * Mth.DEG_TO_RAD).rotateX(-swayX * Mth.DEG_TO_RAD);
            AnimBodyView.toWorld(POINT, r, bob, bodyFov, worldFov, AnimBodyView.ownView() == AnimBodyView.OwnView.SQUEEZE, POINT); // lq-379b: squeezed where drawn
            Vec3 pos = cam.getPosition();
            if (!POINT.isFinite()) return;
            Sample s = fpDrawn[hand == InteractionHand.MAIN_HAND ? 0 : 1];
            if (s == null) s = fpDrawn[hand == InteractionHand.MAIN_HAND ? 0 : 1] = new Sample();
            s.x = pos.x + POINT.x;
            s.y = pos.y + POINT.y;
            s.z = pos.z + POINT.z;
            s.at = Util.getMillis();
        } catch (LinkageError changed) {
            fpBroken = true;
        }
    }

    /**
     * lq-378, first person: puts points of the hand pass (pose-stack space; {@code frame0} is the hand's start frame, as
     * {@link #firstPersonHandFrame} keeps it) on the world pass's screen position, exactly as {@link #recordFirstPerson} does for the
     * tip. Each point in {@code points} is replaced by its offset from the camera in world axes. False (points untouched) when the hand
     * or world FOV was not recorded or a result is not finite.
     */
    public static boolean firstPersonToWorld(LocalPlayer player, Matrix4f frame0, float partialTick, Vector3f... points) {
        double bodyFov = RigPose.lastHandFov(), worldFov = RigPose.lastWorldFov();
        if (!(bodyFov > 0.0) || !(worldFov > 0.0)) return false;
        Camera cam = Minecraft.getInstance().gameRenderer.getMainCamera();
        Matrix4f r = fpR.rotation(cam.rotation().conjugate(fpQ));
        float swayX = (player.getViewXRot(partialTick) - Mth.lerp(partialTick, player.xBobO, player.xBob)) * 0.1F;
        float swayY = (player.getViewYRot(partialTick) - Mth.lerp(partialTick, player.yBobO, player.yBob)) * 0.1F;
        Matrix4f bob = fpBob.set(r).mul(frame0).rotateY(-swayY * Mth.DEG_TO_RAD).rotateX(-swayX * Mth.DEG_TO_RAD);
        for (Vector3f p : points) {
            AnimBodyView.toWorld(p, r, bob, bodyFov, worldFov, AnimBodyView.ownView() == AnimBodyView.OwnView.SQUEEZE, p);
            if (!p.isFinite()) return false;
        }
        return true;
    }

    private static final Vector3f FEED_EYE = new Vector3f(), FEED_POINT = new Vector3f();
    private static final Matrix4f FEED = new Matrix4f();
    private static final org.joml.Quaternionf FEED_Q = new org.joml.Quaternionf();
    private static final PoseStack FEED_STACK = new PoseStack();
    private static boolean feedBroken;

    /**
     * One-pass own body part 2 (item 3): the own body drew a wand in the world pass, so Thaumaturge's first-person wand tip
     * ({@code WandTipTracker.WandSource.tip()}, the start of its own tip effects) is fed from the DRAWN tip. The host's {@code capture} projects a point
     * through the render system's projection and model-view matrices and a pose; its {@code tip()} un-projects it with the world projection and the camera
     * rotation. So the pose given is {@code inverse(modelView) * translate(eye-space tip)}, tip model y 0: the host's own product then reads
     * {@code projection * eye-space tip}. {@code pose} and {@code display} are {@link CastItemAim}'s (the hand frame, the third-person display
     * transform). Compile-time use of the host's public signature only; nothing of its code is copied.
     * PROVISIONAL(wand-on-body-phase-2), part 2b item 4: today this runs only when the body draws a wand, which is the first frame of a swap (the host's
     * WandHandRenderer cancels the hand event for every wand, so the hand is a takeover from the next frame). In that frame the host's own capture comes
     * later in the same frame (hand pass after world pass) and replaces this one (the host stores the last capture per hand), so the two cannot fight.
     */
    static void feedHost(LocalPlayer player, InteractionHand hand, ItemStack stack, PoseStack pose, Matrix4f display, float tipY) {
        if (feedBroken || hostChanged) return;
        try {
            RigTip.drawnTip(pose.last().pose(), display, tipY, FEED_POINT); // camera-relative, world axes
            if (!FEED_POINT.isFinite()) return;
            Camera cam = Minecraft.getInstance().gameRenderer.getMainCamera();
            cam.rotation().conjugate(FEED_Q).transform(FEED_POINT, FEED_EYE); // eye space: the camera rotation undone
            FEED.set(com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix()).invert().translate(FEED_EYE);
            FEED_STACK.setIdentity();
            FEED_STACK.last().pose().set(FEED);
            WandTipTracker.capture(player, hand, stack, FEED_STACK, 0F);
        } catch (LinkageError changed) {
            feedBroken = true;
        }
    }

    /**
     * Called by {@link CastItemAim#apply} with the hand frame the wand is about to be drawn in (aim turn already applied)
     * and its display transform. Records the tip for the holder's hand.
     */
    static void record(LivingEntity entity, InteractionHand hand, PoseStack pose, Matrix4f display, float tipY) {
        RigTip.drawnTip(pose.last().pose(), display, tipY, POINT);
        Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        double x = camera.x + POINT.x, y = camera.y + POINT.y, z = camera.z + POINT.z;
        if (!POINT.isFinite() || entity.distanceToSqr(x, y, z) > NEAR_SQR) return;
        Sample[] pair = SAMPLES.computeIfAbsent(entity, k -> new Sample[] {new Sample(), new Sample()});
        Sample s = pair[hand == InteractionHand.MAIN_HAND ? 0 : 1];
        s.x = x;
        s.y = y;
        s.z = z;
        s.at = Util.getMillis();
    }
}
