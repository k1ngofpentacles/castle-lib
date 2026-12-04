package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.rig.anim.AnimBodyView;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * Rig lq-47: the hand-FOV policy at run time ({@link RigHandFov}). One listener of NeoForge's
 * {@code ViewportEvent.ComputeFov} (posted by {@code ClientHooks.getFieldOfView}, sources :362-366, from
 * {@code GameRenderer.getFov} for the world pass, {@code usedConfiguredFov} true, and for the hand pass, false; both with
 * the same camera and partial tick in one frame, world first).
 *
 * <p>World pass: remembers the event's FOV. Hand pass: the remembered world FOV holds the same death and fluid factor as
 * the hand pass's value ({@code eventFov / 70}), so the camera FOV without them is {@code world * 70 / eventFov}; the
 * hand FOV is {@link RigHandFov#handFov} of that (clamped, then times the factor again). Unclamped this is exactly the
 * world FOV. The remembered value is dropped after the hand pass, so a frame without a world pass changes nothing.
 *
 * <p>Priority (lq-47 fix): the listener runs at {@link EventPriority#LOWEST}. World pass: every NORMAL and higher
 * listener (the render harness's scene {@code fov}, a zoom mod) has changed the value already, so the remembered world FOV
 * is the final one (at NORMAL the harness's listener ran after ours: the harness's FOV 50 and 110 both left a remembered
 * 77 = 70 x 1.1, the option times the speed modifier, and the same hand FOV). Hand pass: being among the last listeners,
 * our write wins over every NORMAL and higher listener; only a LOWEST listener registered after ours (bus order within
 * one priority = registration order) could change it again. A higher-priority hand-pass change by another mod is kept
 * as part of the ratio {@code eventFov / 70}. The event is not cancellable; {@code receiveCanceled} stays false.
 *
 * <p>Idle cost (policy VANILLA, no override): one volatile int read per event.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class RigHandFovEvents {
    /** 0 = VANILLA and not recording; 1 = CAMERA; 2 = VANILLA, recording the hand FOV (an explicit override is set); 3 = BODY (lq-214 P2c, records both). */
    private static volatile int mode;
    private static volatile RigHandFov.Settings data = RigHandFov.Settings.DEFAULT;
    private static volatile RigHandFov.Policy override;
    private static volatile double[] bodyOverride;
    private static double world = Double.NaN;
    private static volatile double lastHand = Double.NaN;
    private static volatile double lastWorld = Double.NaN;

    private RigHandFovEvents() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        int m = mode;
        if (m == 0) return;
        if (event.usedConfiguredFov()) {
            double w = event.getFOV();
            if (m == 1) world = w;
            lastWorld = w;
            return;
        }
        double fov = event.getFOV();
        if (m == 3) {
            // lq-214 P2c, PROVISIONAL(fp-body-fov): the body's own FOV from the FOV option (not the sprint or effect modifier)
            RigHandFov.Settings s = data;
            double[] o = bodyOverride;
            double natural = o != null ? o[0] : s.body().natural(), share = o != null ? o[1] : s.body().share();
            fov = RigHandFov.bodyFov(Minecraft.getInstance().options.fov().get(), fov, natural, share, s.min(), s.max());
            event.setFOV(fov);
        } else if (m == 1) {
            RigHandFov.Settings s = data;
            double w = world;
            world = Double.NaN;
            double base = fov > 0.0 ? w * RigHandFov.VANILLA_HAND_BASE / fov : Double.NaN;
            fov = RigHandFov.handFov(base, fov, RigHandFov.Policy.CAMERA, s.min(), s.max());
            event.setFOV(fov);
        }
        lastHand = fov;
    }

    /** Publishes the data file's values (resource reload). */
    static void data(RigHandFov.Settings settings) {
        data = settings;
        publish();
        refresh();
    }

    static void override(RigHandFov.Policy policy) {
        override = policy;
        refresh();
    }

    /** PROVISIONAL(fp-body-fov): an override of the body-FOV numbers for every mod; NaN in either clears it. */
    static void bodyOverride(double natural, double share) {
        bodyOverride = Double.isNaN(natural) || Double.isNaN(share) ? null : new double[] {natural, share};
        publish();
    }

    /** The lint and the tip conversion read the numbers in force from {@link AnimBodyView}. */
    private static void publish() {
        RigHandFov.Settings s = data;
        double[] o = bodyOverride;
        AnimBodyView.configure(o == null ? s.config()
                : new AnimBodyView.Config(o[0], o[1], s.min(), s.max(), s.human()));
    }

    /** The body FOV in force for the current FOV option, degrees, before the death and fluid factor (override, else data). */
    static double bodyFov() {
        RigHandFov.Settings s = data;
        double[] o = bodyOverride;
        RigHandFov.BodyFov b = o != null ? new RigHandFov.BodyFov(o[0], o[1], "OVERRIDE", "RigPose.setBodyFov") : s.body();
        return RigHandFov.bodyFov(Minecraft.getInstance().options.fov().get(), b, s.min(), s.max());
    }

    static RigHandFov.Policy policy() {
        RigHandFov.Policy o = override;
        return o != null ? o : data.handFov();
    }

    static double lastHandFov() {
        return lastHand;
    }

    static double lastWorldFov() {
        return lastWorld;
    }

    private static void refresh() {
        RigHandFov.Policy p = policy();
        world = Double.NaN;
        mode = p == RigHandFov.Policy.CAMERA ? 1 : p == RigHandFov.Policy.BODY ? 3 : override != null ? 2 : 0;
    }
}
