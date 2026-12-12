package dev.movingcastle.castlelib.client.rig;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.rig.RigEye;
import dev.movingcastle.castlelib.rig.RigHeadEye;
import dev.movingcastle.castlelib.rig.anim.AnimInertia;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * The own camera follows the posed head ({@code own_body_view = c80}, first person, the local player; USER via the combat chief 2026-12-11: "the camera
 * still isnt following the head"; rule docs/design/castle-lib-animation-api.md:391-398). One-pass own body (brief castle-lib-one-pass part 1): at the
 * start of each frame, before {@code Camera.setup} moves the camera, {@link OwnBodyDraw#prePose} poses the model once; at the end of its
 * {@code setupAnim} hooks ({@code RigPose.afterSetupAnim}) this class reads where the posed head part's FACE eye is
 * ({@link RigHeadEye#partEye}: 2 px forward of the axis, DECIDED(eye-halfway-back), USER 2026-12-11), in the body frame (right, up, forward, blocks from the feet), by
 * transforming the part's eye through the pose stack (so the stance yaw, the ground offset, the root, the sneak drop and every other stack move are in
 * it). {@code Camera.setup} (the same frame) puts the camera there; with no fresh record the camera keeps {@link RigEye}'s offset. The world draw
 * ({@link OwnBodyDraw#beginWorld}) reads the same eye again, in world space, only for the probe: the camera and the drawn head's eye must agree. A change
 * of source is inertialized ({@link AnimInertia}), so the eye never jumps. The view DIRECTION is not touched. Client thread only.
 */
public final class RigHeadEyeRecord {
    /** PROVISIONAL(eye-source-blend): ticks the camera eases from one source to the other (posed head, RigEye's neck chain). */
    public static final double SWITCH_TICKS = 4.0;
    /** A record is fresh when taken in this camera frame (the pose for the camera runs at the head of the same {@code Camera.setup}). */
    private static final long FRESH_FRAMES = 0;

    private static final Vector3f P = new Vector3f();
    private static final Vector4f V = new Vector4f();
    /** 0 idle, 1 the pose for the camera (stack at the feet), 2 the world draw (stack relative to the camera). */
    private static int mode;
    /** True while the posed head drives the camera this frame (vanilla's walk bob is then not applied: its movement is the posed head's). */
    private static boolean drivesView;
    /** The root's vertical shift (blocks) in the record, and its low-pass for the steadied head (view bobbing off). */
    private static float recRise;
    private static double steadyRise = Double.NaN, steadyAt;
    /** The renderer's own offset (a crouching player is drawn 2/16 lower): part of where the body is drawn, so part of the head's place. */
    private static final Vector3f OFF = new Vector3f();

    /** The last record: the head eye in the body frame, the camera frame it was taken in, its partial tick. */
    private static final float[] REC = new float[3];
    private static long recFrame = Long.MIN_VALUE;
    private static long camFrame;
    private static java.lang.ref.WeakReference<LivingEntity> recEntity = new java.lang.ref.WeakReference<>(null);

    // inertialization of the three offset channels
    private static final AnimInertia.Holder HOLDER = new AnimInertia.Holder();
    private static final int[] SLOT = {HOLDER.slot(910_001), HOLDER.slot(910_002), HOLDER.slot(910_003)};
    private static int lastSource = -1; // 0 fallback, 1 posed
    private static final double[] OUT = new double[3];

    // probe
    private static final double[] PROBE = new double[11];

    private RigHeadEyeRecord() {
    }

    /**
     * Called by {@code OwnBodyDraw.prePose} before it poses the model for the camera: the stack starts at the feet (identity), so the eye comes out in
     * world axes from the feet, plus {@code renderOffset} (the dispatcher's own offset for the renderer: a crouching player is drawn 2/16 lower).
     */
    static void beginPre(net.minecraft.world.phys.Vec3 renderOffset) {
        OFF.set((float) renderOffset.x, (float) renderOffset.y, (float) renderOffset.z);
        mode = 1;
    }

    /** Called by {@code OwnBodyDraw.beginWorld}: the dispatcher's stack is camera-relative; the capture only reads the drawn eye for the probe. */
    static void beginWorld() {
        mode = 2;
    }

    static void end() {
        mode = 0;
    }

    /**
     * Called at the end of {@code RigPose.afterSetupAnim} for every entity (one int read): while the own body is posed for the camera ({@link #beginPre})
     * or drawn in the world pass ({@link #beginWorld}) and {@code entity} is the local player, reads the posed head's face eye. {@code stack} is the
     * renderer's stack with everything the hooks put on it. The pose for the camera records it (body frame); the world draw only notes the drawn eye
     * in world space for the probe.
     */
    public static void capture(HumanoidModel<?> hm, LivingEntity entity, float partial, PoseStack stack) {
        int m = mode;
        if (m == 0 || stack == null || entity != Minecraft.getInstance().player) return;
        RigHeadEye.partEye(hm.head.x, hm.head.y, hm.head.z, hm.head.xRot, hm.head.yRot, hm.head.zRot, P);
        V.set(P.x, P.y, P.z, 1F);
        stack.last().pose().transform(V);
        if (m == 2) OwnBodyDraw.markDrew();
        if (m == 2) { // the world draw: the stack is relative to the camera, the camera's position is where it was set this frame
            net.minecraft.world.phys.Vec3 cp = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            PROBE[3] = cp.x + V.x;
            PROBE[4] = cp.y + V.y;
            PROBE[5] = cp.z + V.z;
            return;
        }
        RollView.captureHead(stack.last().pose(), hm.head.xRot, hm.head.yRot, hm.head.zRot); // a flagged clip (the rolls): the camera also turns with the head
        V.add(OFF.x, OFF.y, OFF.z, 0F); // the pose stood the body at the feet; the dispatcher adds the renderer's offset
        float bodyYaw = Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot);
        RigHeadEye.worldToBody(V.x, V.y, V.z, bodyYaw, REC);
        float[] root = RigPose.lastRoot(entity);
        recRise = root == null ? 0F : dev.movingcastle.castlelib.rig.math.RigRootMath.clampY(root[1], root[4], root[5]) * RigEye.BLOCKS_PER_PX;
        recFrame = camFrame;
        recEntity = new java.lang.ref.WeakReference<>(entity);
    }

    /** True while the posed head drives this frame's camera (set by {@link RigEyeCamera}, cleared at each {@code Camera.setup}). */
    public static boolean drivesView() {
        return drivesView;
    }

    static void drivesView(boolean on) {
        drivesView = on;
    }

    private static double bobWeight = 1.0, bobAt = Double.NaN;

    /** True while vanilla's walk bob is not simply on: the posed head drives the camera, or the bob is still easing back. One read and a compare. */
    public static boolean bobActive() {
        return drivesView || bobWeight < 1.0;
    }

    /**
     * The share of vanilla's walk bob that applies this frame: 1 when the posed head does not drive the camera, 0 when it does, easing over the same
     * {@link #SWITCH_TICKS} as the eye's own handover so a source switch never jumps the bob. Advances by the game time since the last call (the world
     * and the hand pass ask in one frame: no time passes between them). Render thread.
     */
    public static double bobScale(double nowTicks) {
        double target = drivesView ? 0.0 : 1.0;
        if (Double.isNaN(bobAt) || nowTicks < bobAt - 1.0E-6 || nowTicks - bobAt > 20.0) bobWeight = target;
        else {
            double step = (nowTicks - bobAt) / SWITCH_TICKS;
            bobWeight = bobWeight < target ? Math.min(target, bobWeight + step) : Math.max(target, bobWeight - step);
        }
        bobAt = nowTicks;
        return bobWeight;
    }

    /**
     * View bobbing OFF: the camera follows a steadied head. The root's vertical shift in the record ({@code recRise}: the rise and dip of the stride)
     * is replaced by its low-pass ({@link RigHeadEye#STEADY_TICKS}), so a slow change (the crouch's drop) still lowers the eye and the stride's bob does not.
     * Returns the amount to take off the eye's height, blocks. Call once per camera frame, with the posed head in use.
     */
    static double steadyDrop(double nowTicks) {
        if (Double.isNaN(steadyRise) || nowTicks < steadyAt - 1.0E-6 || nowTicks - steadyAt > 10.0) {
            steadyRise = recRise;
        } else {
            steadyRise = RigHeadEye.steady(recRise, steadyRise, nowTicks - steadyAt, RigHeadEye.STEADY_TICKS);
        }
        steadyAt = nowTicks;
        return recRise - steadyRise;
    }

    static void forgetSteady() {
        steadyRise = Double.NaN;
    }

    /** Called once per camera frame (the mixin), before {@link #fresh}. */
    public static void nextCameraFrame() {
        camFrame++;
    }

    /** True when the last record is of this player and was taken in this camera frame or the one before. */
    public static boolean fresh(LivingEntity entity) {
        return recEntity.get() == entity && camFrame - recFrame <= FRESH_FRAMES; // the instance, not the id: a respawned player reuses the id
    }

    /** The world-space camera offset of the posed head: {@code feet + body-frame record (turned by the body yaw) - base}, into {@code d}. */
    public static void posedOffset(LivingEntity e, float partial, double baseX, double baseY, double baseZ, double[] d) {
        float bodyYaw = Mth.rotLerp(partial, e.yBodyRotO, e.yBodyRot);
        double fx = Mth.lerp(partial, e.xo, e.getX()), fy = Mth.lerp(partial, e.yo, e.getY()), fz = Mth.lerp(partial, e.zo, e.getZ());
        d[0] = fx + RigEye.worldX(REC, bodyYaw) - baseX;
        d[1] = fy + REC[1] - baseY;
        d[2] = fz + RigEye.worldZ(REC, bodyYaw) - baseZ;
    }

    /**
     * The offset the camera takes: {@code target} (3, world) is the source's offset, {@code source} 0 (RigEye's) or 1 (the posed head). A change of source
     * starts a decay of the difference ({@link AnimInertia}); the result goes into {@code d}.
     */
    public static void inertialize(double[] target, int source, double nowTicks, double[] d) {
        double len = source != lastSource && lastSource >= 0 ? SWITCH_TICKS : 0;
        lastSource = source;
        for (int i = 0; i < 3; i++) {
            if (SLOT[i] < 0) {
                d[i] = target[i];
                continue;
            }
            d[i] = target[i] + HOLDER.step(SLOT[i], target[i], nowTicks, len);
        }
    }

    /** Forgets the source (the view left c80, the camera left first person): the next use starts clean. */
    public static void reset() {
        lastSource = -1;
        drivesView = false;
        steadyRise = Double.NaN;
        recEntity = new java.lang.ref.WeakReference<>(null);
    }

    /**
     * Eases the camera out of the posed source when the eye path stops applying (sleeping, gliding, swimming, the view leaving c80): the last offset
     * decays to {@code target} (vanilla's eye, or RigEye's offset) through {@link AnimInertia}. Returns true while the result {@code d} still differs
     * from {@code target}; false (and the source forgotten) once it has settled or when nothing was in use.
     */
    public static boolean easeOut(double[] target, double nowTicks, double[] d) {
        if (lastSource < 0) return false;
        inertialize(target, 2, nowTicks, d);
        boolean settled = true;
        for (int i = 0; i < 3; i++) if (Math.abs(d[i] - target[i]) > 1.0E-4) settled = false;
        if (settled) lastSource = -1;
        return !settled;
    }

    /** Probe, called by the camera mixin after the position is set: the camera's eye and the source used (0 RigEye, 1 posed head). */
    public static void noteRigEye(double x, double y, double z) {
        PROBE[8] = x;
        PROBE[9] = y;
        PROBE[10] = z;
    }

    public static void noteCamera(double x, double y, double z, int source) {
        PROBE[0] = x;
        PROBE[1] = y;
        PROBE[2] = z;
        PROBE[6] = source;
        PROBE[7] = camFrame - recFrame;
    }

    /**
     * Harness read (reflection): the camera's eye x y z, the head part's eye x y z of the last drawn frame (world, blocks), the source (0 RigEye,
     * 1 posed head) and how many camera frames old the record was when the camera read it. Render thread.
     */
    public static double[] probe() {
        return PROBE;
    }
}
