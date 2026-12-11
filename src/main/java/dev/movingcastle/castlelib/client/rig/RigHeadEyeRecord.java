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
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * The own camera follows the posed head ({@code own_body_view = c80}, first person, the local player; USER via the combat chief 2026-12-11: "the camera
 * still isnt following the head"; rule docs/design/castle-lib-animation-api.md:391-398). The own body is drawn each frame in the hand pass
 * ({@link OwnBodyDraw}); at the end of its {@code setupAnim} hooks ({@code RigPose.afterSetupAnim}) this class reads where the drawn head part's eye
 * is, in the body frame (right, up, forward, blocks from the feet), by transforming the part's eye through the pose stack (so the stance yaw, the
 * ground offset, the root, the sneak drop and every other stack move are in it) and taking the draw's own frame back out. The next
 * {@code Camera.setup} (one frame later: the hand pass runs after the camera of its frame) puts the camera there; with no fresh record the camera keeps
 * {@link RigEye}'s offset. A change of source is inertialized ({@link AnimInertia}), so the eye never jumps. The view DIRECTION is not touched. Client
 * thread only.
 */
public final class RigHeadEyeRecord {
    /** PROVISIONAL(eye-source-blend): ticks the camera eases from one source to the other (posed head, RigEye's neck chain). */
    public static final double SWITCH_TICKS = 4.0;
    /** A record is fresh when taken in this camera frame or the one before. */
    private static final long FRESH_FRAMES = 1;

    private static final Matrix4f INV = new Matrix4f(), TMP = new Matrix4f();
    private static final Vector3f P = new Vector3f();
    private static final Vector4f V = new Vector4f();
    private static final float[] B = new float[3];
    private static boolean armed;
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
     * Called by {@code OwnBodyDraw.draw} before it pushes its frame: {@code base} the hand pass's stack as it is (bob and hurt), {@code frame} the
     * draw's own frame ({@code OwnBodyMath.frameBack}). Their product is taken back out of the stack at the capture.
     */
    static void begin(Matrix4f base, Matrix4f frame, net.minecraft.world.phys.Vec3 renderOffset) {
        INV.set(base).mul(frame).invert();
        OFF.set((float) renderOffset.x, (float) renderOffset.y, (float) renderOffset.z);
        armed = true;
    }

    static void end() {
        armed = false;
    }

    /**
     * Called at the end of {@code RigPose.afterSetupAnim} for every entity (one boolean read): when the own body is being drawn and {@code entity} is the
     * local player, records the drawn head's eye. {@code stack} is the renderer's stack with everything the hooks put on it.
     */
    public static void capture(HumanoidModel<?> hm, LivingEntity entity, float partial, PoseStack stack) {
        if (!armed || stack == null || entity != Minecraft.getInstance().player) return;
        RigHeadEye.partEye(hm.head.x, hm.head.y, hm.head.z, hm.head.xRot, hm.head.yRot, hm.head.zRot, P);
        V.set(P.x, P.y, P.z, 1F);
        stack.last().pose().transform(V);
        INV.transform(V); // world axes, blocks, from the draw's feet (the body drawn EYE_BACK_PX behind where it is)
        V.add(OFF.x, OFF.y, OFF.z, 0F); // the draw stood the body at feet + render offset; the camera wants the eye from the feet
        // the camera wants the eye of the body where it is, not where it is drawn: the draw's offset is not part of the head's place
        float bodyYaw = Mth.rotLerp(partial, entity.yBodyRotO, ((LivingEntity) entity).yBodyRot);
        RigHeadEye.worldToBody(V.x, V.y, V.z, bodyYaw, REC);
        recFrame = camFrame;
        recEntity = new java.lang.ref.WeakReference<>(entity);
        double fx = Mth.lerp(partial, entity.xo, entity.getX()), fy = Mth.lerp(partial, entity.yo, entity.getY()), fz = Mth.lerp(partial, entity.zo, entity.getZ());
        double[] w = PROBE;
        w[3] = fx + RigEye.worldX(REC, bodyYaw);
        w[4] = fy + REC[1];
        w[5] = fz + RigEye.worldZ(REC, bodyYaw);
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
