package dev.movingcastle.castlelib.client.cast;

import com.leclowndu93150.thaumaturge.client.casters.WandTipTracker;
import com.leclowndu93150.thaumaturge.client.model.WandItemSpecialRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.cast.CastState;
import dev.movingcastle.castlelib.rig.RigTip;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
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
        if (entity == mc.player && mc.options.getCameraType().isFirstPerson()) {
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
