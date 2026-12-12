package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.client.anim.AnimClientConfig;
import dev.movingcastle.castlelib.rig.RigEye;
import dev.movingcastle.castlelib.rig.RigEyeWall;
import dev.movingcastle.castlelib.rig.anim.AnimBodyView;
import dev.movingcastle.castlelib.rig.RigEyeFloor;
import net.minecraft.client.Minecraft;
import org.joml.Quaternionf;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;

/**
 * lq-440 part A, PROVISIONAL(eye-on-the-neck): the first-person camera moves with {@link RigEye} (the eye on arcs about the neck). Called at the
 * end of {@code Camera.setup} ({@code CameraEyeMixin}), after vanilla's eye-height lerp, first person only. Idle cost: one volatile read.
 * Client thread only (one scratch array).
 */
public final class RigEyeCamera {
    private static final float[] OFF = new float[3];

    private RigEyeCamera() {
    }

    /** True when this entity's view takes the eye offset: the local player, standing or crouching (the body upright under the head). */
    public static boolean applies(Entity entity) {
        // DECIDED(eye-halfway-back), USER 2026-12-11, chief's rule: under c80 with own_body on the camera is ALWAYS the face eye, whatever eye_on_neck says (the body is
        // drawn from where it is, so a camera on the head axis would sit 2 px behind its own eye point); eye_on_neck only governs today
        boolean face = AnimBodyView.ownView() == AnimBodyView.OwnView.C80 && AnimClientConfig.ownBody();
        if (!AnimClientConfig.eyeOnNeck() && !face) return false;
        if (!(entity instanceof LivingEntity living) || entity != Minecraft.getInstance().player) return false;
        if (living.isSleeping() || living.isFallFlying() || living.isVisuallySwimming() || living.isAutoSpinAttack()) return false;
        Pose pose = living.getPose();
        return pose == Pose.STANDING || pose == Pose.CROUCHING;
    }

    /** The head's yaw relative to the body, degrees, partial-tick lerped (the third-person model's netHeadYaw). */
    public static float yawRel(LivingEntity e, float partial) {
        return Mth.wrapDegrees(Mth.rotLerp(partial, e.yHeadRotO, e.yHeadRot) - Mth.rotLerp(partial, e.yBodyRotO, e.yBodyRot));
    }

    /**
     * The head of {@code Camera.setup}, before the camera moves (one-pass own body, part 1 item 4): a new camera frame starts, and the local player's model
     * is posed once for it ({@link OwnBodyDraw#prePose}), so the camera takes this frame's head, not the last one's. First person only; the view's bob
     * flag is cleared here and set again if the posed head drives the camera.
     */
    public static void beforeSetup(Entity entity, boolean detached, float partial) {
        RigHeadEyeRecord.drivesView(false);
        RollView.frameStart();
        OwnBodyDraw.beginFrame(); // the one gate of the frame starts shut
        if (detached || !(entity instanceof net.minecraft.client.player.LocalPlayer player) || entity != Minecraft.getInstance().player) return;
        if (!applies(entity) || AnimBodyView.ownView() != AnimBodyView.OwnView.C80 || !AnimClientConfig.ownBody()) return;
        RigHeadEyeRecord.nextCameraFrame();
        OwnBodyDraw.prePose(player, partial);
    }

    /** The camera left the eye-on-the-neck path (third person, a pose that does not apply): the posed-head source starts clean next time. */
    public static void notApplied() {
        resetFloorState();
        RigHeadEyeRecord.reset();
    }

    /**
     * Step B review 3: forgets the wall pull and the held floor push (a crawl or a swim after a roll, a third-person frame, the eye path not applying): a stale
     * push must not pop back when the path applies again.
     */
    public static void resetFloorState() {
        pullAt = Double.NaN;
        floorHeld = false;
        floorAt = Double.NaN;
        FLOOR_PREV[0] = FLOOR_PREV[1] = FLOOR_PREV[2] = 0.0;
    }

    /**
     * The camera's offset from vanilla's position {@code (bx, by, bz)} into {@code d}: with {@code own_body_view = c80}, {@code own_body} on and a
     * fresh record of the drawn head ({@link RigHeadEyeRecord}), the posed head's eye; otherwise {@link #worldOffset(Entity, float, double[])} (RigEye's
     * neck chain, exactly as before: {@code today} never reaches the record). A change of source is inertialized.
     */
    public static void cameraOffset(Entity entity, float partial, double bx, double by, double bz, double[] d) {
        cameraOffset(entity, partial, bx, by, bz, d, null);
    }

    /**
     * As above; {@code lookRotation} is the camera's rotation quaternion before the roll's orientation is applied (null: none). With a flagged clip driving
     * the view, the wall pull-back casts along the camera's own forward and the eye is cleared of floors and ceilings ({@link RigEyeFloor}, step B 0.9.6.5);
     * without one nothing of that runs and the numbers are the ones of 0.9.6.4.
     */
    public static void cameraOffset(Entity entity, float partial, double bx, double by, double bz, double[] d, Quaternionf lookRotation) {
        worldOffset(entity, partial, d);
        double now = ((LivingEntity) entity).tickCount + partial;
        if (!(entity instanceof net.minecraft.world.entity.player.Player) || AnimBodyView.ownView() != AnimBodyView.OwnView.C80 || !AnimClientConfig.ownBody()) {
            resetFloorState(); // this path never clears floors: no stale push or pull
            System.arraycopy(d, 0, TARGET, 0, 3);
            if (RigHeadEyeRecord.easeOut(TARGET, now, d)) return; // the view left c80 mid-pose: the difference decays, no snap
            System.arraycopy(TARGET, 0, d, 0, 3);
            return;
        }
        LivingEntity living = (LivingEntity) entity;
        RigHeadEyeRecord.noteRigEye(bx + d[0], by + d[1], bz + d[2]);
        // dead (the corpse's roll), swimming or crawling (the decaying swim tilt): RigEye's offset, as the own body is not drawn then either
        boolean posed = !living.isDeadOrDying() && living.getSwimAmount(partial) < 0.01F && RigHeadEyeRecord.fresh(living);
        int source = posed ? 1 : 0; // 0 RigEye's offset, 1 the posed head, 2 the fallback face eye
        if (posed) {
            RigHeadEyeRecord.posedOffset(living, partial, bx, by, bz, TARGET);
            RigHeadEyeRecord.drivesView(true); // the posed head's movement replaces vanilla's walk bob (GameRendererViewCueMixin)
            // view bobbing OFF (USER card 2026-12-11, "On: full motion; off: steadied head"): the stride's rise and dip of the root is filtered out of the eye
            if (!Minecraft.getInstance().options.bobView().get()) TARGET[1] -= RigHeadEyeRecord.steadyDrop(now);
            else RigHeadEyeRecord.forgetSteady();
        } else {
            System.arraycopy(d, 0, TARGET, 0, 3);
            // DECIDED(eye-halfway-back), USER 2026-12-11: the fallback (F1, invisible, a cancelled render, no record) is the face eye too, so a fallback never slides the
            // camera 0.117 block back. Not for a corpse or a swimmer (their draw does not exist; RigEye's offset as before).
            if (!living.isDeadOrDying() && living.getSwimAmount(partial) < 0.01F) {
                source = 2; // its own source: the face term never switches on or off inside one source (a swim amount crossing 0.01 is an inertialized handover)
                float pitch = living.getViewXRot(partial), yaw = living.getViewYRot(partial);
                if (AnimClientConfig.eyeOnNeckEffective()) { // always true under c80 with the own body on (the head bows on the neck chain then)
                    // RigEye's chain, plus the eye point 2 px forward along the look
                    net.minecraft.world.phys.Vec3 look = living.getViewVector(partial);
                    double face = dev.movingcastle.castlelib.rig.RigHeadEye.EYE_FORWARD_PX * RigEye.BLOCKS_PER_PX;
                    TARGET[0] += look.x * face;
                    TARGET[1] += look.y * face;
                    TARGET[2] += look.z * face;
                } else {
                    dev.movingcastle.castlelib.rig.RigHeadEye.faceOffsetFromVanilla(pitch, yaw, TARGET); // eye_on_neck off: RigEye's chain is not in d
                }
            }
        }
        RigHeadEyeRecord.inertialize(TARGET, source, now, d);
        // a flagged roll drives the view (source 1, the posed head): the camera's forward, up and left of this frame, for the wall cast and the near plane
        boolean roll = source == 1 && lookRotation != null && RollView.cameraActive() && RigHeadEyeRecord.drivesView() && rollAxes(lookRotation);
        if (source != 0) wallPull(living, partial, now, bx, by, bz, d, roll);
        else pullAt = Double.NaN;
        if (roll || floorHeld) floorClear(living, now, bx + d[0], by + d[1], bz + d[2], roll, lookRotation, d);
        RigHeadEyeRecord.noteCamera(bx + d[0], by + d[1], bz + d[2], source);
    }

    /**
     * The eye path does not apply this frame (sleeping, gliding, swimming; first person, the local player): the last posed offset decays to vanilla's eye
     * through the inertia holder. Returns true when {@code d} is to be added to the camera.
     */
    public static boolean exitOffset(Entity entity, float partial, double[] d) {
        if (!(entity instanceof LivingEntity living) || entity != Minecraft.getInstance().player) return false;
        TARGET[0] = TARGET[1] = TARGET[2] = 0;
        return RigHeadEyeRecord.easeOut(TARGET, living.tickCount + partial, d);
    }

    private static final double[] TARGET = new double[3];

    /** The wall pull-back of the last camera frame (blocks) and its game time; NaN time = none held. */
    private static double pullPrev, pullAt = Double.NaN;

    /**
     * One-pass own body, part 3 item 1 (USER card 2026-12-11, "Pull the eye back near a block"): within 0.1 block of a solid block in front of the face
     * eye the eye pulls back along the look toward the head's axis ({@link RigEyeWall}), so the near plane never passes the wall. {@code d} is the offset from
     * {@code (bx, by, bz)} to the eye; it gets the pull taken off. The release is eased, the pull-in immediate.
     */
    private static void wallPull(LivingEntity living, float partial, double now, double bx, double by, double bz, double[] d, boolean roll) {
        net.minecraft.world.level.Level level = living.level();
        double maxLen = dev.movingcastle.castlelib.rig.RigHeadEye.EYE_FORWARD_PX * RigEye.BLOCKS_PER_PX;
        double lx, ly, lz;
        if (roll) { // the camera's real forward (the drawn head's, step B)
            lx = AXES[0];
            ly = AXES[1];
            lz = AXES[2];
        } else {
            net.minecraft.world.phys.Vec3 look = living.getViewVector(partial);
            lx = look.x;
            ly = look.y;
            lz = look.z;
        }
        double ex = bx + d[0], ey = by + d[1], ez = bz + d[2];
        double target = RigEyeFloor.wallTarget(level, living, ex, ey, ez, lx, ly, lz, maxLen);
        double dt = Double.isNaN(pullAt) || now < pullAt ? 99 : now - pullAt;
        double pull = Double.isNaN(pullAt) ? target : RigEyeWall.smooth(pullPrev, target, dt, maxLen);
        pullPrev = pull;
        pullAt = now;
        if (pull <= 0) return;
        d[0] -= lx * pull;
        d[1] -= ly * pull;
        d[2] -= lz * pull;
    }

    // ---- step B (0.9.6.5-prov, PROVISIONAL(eye-floor-clear)): the near plane out of floors and ceilings in a flagged roll ----

    private static final double[] AXES = new double[9]; // the camera's forward (0-2), up (3-5), left (6-8) this frame
    private static final double[] FLOOR_TARGET = new double[3];
    private static final double[] FLOOR_NOW = new double[3];
    private static final double[] FLOOR_RESIDUAL = new double[3];
    private static final double[] FLOOR_PREV = new double[3];
    private static final org.joml.Quaternionf ROLL_Q = new org.joml.Quaternionf();
    private static final org.joml.Vector3f ROLL_V = new org.joml.Vector3f();
    private static double floorAt = Double.NaN;
    private static boolean floorHeld;
    /** The largest displacement the clearance applied since the last {@link #resetFloorMax}, blocks (for the probe and the tests). */
    private static double floorMax;

    /** The camera's axes of this frame's roll orientation into {@link #AXES}; false when the head does not drive the camera. */
    private static boolean rollAxes(Quaternionf lookRotation) {
        if (!RollView.previewBlend(lookRotation, ROLL_Q)) return false;
        axesOf(ROLL_Q);
        return true;
    }

    /** The camera's forward, up and left for the rotation {@code q} into {@link #AXES}. */
    private static void axesOf(Quaternionf q) {
        ROLL_Q.set(q);
        ROLL_V.set(0F, 0F, -1F);
        ROLL_Q.transform(ROLL_V);
        AXES[0] = ROLL_V.x;
        AXES[1] = ROLL_V.y;
        AXES[2] = ROLL_V.z;
        ROLL_V.set(0F, 1F, 0F);
        ROLL_Q.transform(ROLL_V);
        AXES[3] = ROLL_V.x;
        AXES[4] = ROLL_V.y;
        AXES[5] = ROLL_V.z;
        ROLL_V.set(-1F, 0F, 0F);
        ROLL_Q.transform(ROLL_V);
        AXES[6] = ROLL_V.x;
        AXES[7] = ROLL_V.y;
        AXES[8] = ROLL_V.z;
    }

    /**
     * Pulls the eye out of the floor, ceiling or wall the near plane would enter: the wanted displacement ({@link RigEyeFloor#clear}) when {@code roll}, else
     * zero; each axis pushes at once and eases out ({@link RigEyeFloor#smooth}). {@code (ex, ey, ez)} is the eye after the wall pull; {@code d} gets the
     * displacement added. Runs only while a flagged clip drives the view, and until the held push has eased to nothing.
     */
    private static void floorClear(LivingEntity living, double now, double ex, double ey, double ez, boolean roll, Quaternionf lookRotation, double[] d) {
        // the plane's axes: the roll's (already in AXES), or, while a held push eases out after the roll, the camera's own (the look) so the held push can be re-checked
        boolean axes = roll;
        if (!roll && lookRotation != null) {
            axesOf(lookRotation);
            axes = true;
        }
        double halfW = 0.0, halfH = 0.0;
        if (axes) {
            Minecraft mc = Minecraft.getInstance();
            // step B review 1: the REAL projection fov (the last ComputeFov value: sprint, Speed, water), not the option's
            halfH = RigEyeFloor.halfHeight(ProjectionFov.get(mc.options.fov().get()));
            halfW = halfH * ((double) mc.getWindow().getWidth() / Math.max(1, mc.getWindow().getHeight()));
        }
        if (roll) {
            RigEyeFloor.clear(living.level(), ex, ey, ez, AXES, halfW, halfH, FLOOR_TARGET);
        } else {
            FLOOR_TARGET[0] = FLOOR_TARGET[1] = FLOOR_TARGET[2] = 0.0;
        }
        double dt = Double.isNaN(floorAt) || now < floorAt ? 99 : now - floorAt;
        for (int i = 0; i < 3; i++) FLOOR_NOW[i] = RigEyeFloor.smooth(FLOOR_PREV[i], FLOOR_TARGET[i], dt);
        // step B review 4: the eased (held) push is checked against the shapes every frame; an axis that is not clear takes the fresh target instead
        if (axes && (FLOOR_NOW[0] != 0.0 || FLOOR_NOW[1] != 0.0 || FLOOR_NOW[2] != 0.0)) {
            RigEyeFloor.clear(living.level(), ex + FLOOR_NOW[0], ey + FLOOR_NOW[1], ez + FLOOR_NOW[2], AXES, halfW, halfH, FLOOR_RESIDUAL);
            if (FLOOR_RESIDUAL[0] != 0.0 || FLOOR_RESIDUAL[1] != 0.0 || FLOOR_RESIDUAL[2] != 0.0) {
                if (!roll) RigEyeFloor.clear(living.level(), ex, ey, ez, AXES, halfW, halfH, FLOOR_TARGET); // the fresh target the held push stood in for
                for (int i = 0; i < 3; i++) if (FLOOR_RESIDUAL[i] != 0.0) FLOOR_NOW[i] = FLOOR_TARGET[i];
            }
        }
        boolean any = false;
        double len2 = 0.0;
        for (int i = 0; i < 3; i++) {
            double v = FLOOR_NOW[i];
            FLOOR_PREV[i] = v;
            d[i] += v;
            len2 += v * v;
            if (v != 0.0) any = true;
        }
        floorAt = now;
        floorHeld = any;
        if (len2 > floorMax * floorMax) floorMax = Math.sqrt(len2);
    }

    /** The largest displacement applied since the last reset, blocks. */
    public static double floorMax() {
        return floorMax;
    }

    public static void resetFloorMax() {
        floorMax = 0.0;
    }

    /** The world-space eye offset of {@code entity}'s look into {@code d} (3: x, y, z, blocks). Call only when {@link #applies}. */
    public static void worldOffset(Entity entity, float partial, double[] d) {
        LivingEntity living = (LivingEntity) entity;
        float bodyYaw = Mth.rotLerp(partial, living.yBodyRotO, living.yBodyRot);
        if (entity instanceof net.minecraft.world.entity.player.Player player) {
            // lq-440 E, canon T4 part A: the eye goes where the posed rig puts it (the canon lean past 60 down; the sneak body's eye while sneaking)
            RigEye.offsetFor(player, partial, OFF);
        } else {
            RigEye.offset(entity.getViewXRot(partial), yawRel(living, partial), OFF);
        }
        d[0] = RigEye.worldX(OFF, bodyYaw);
        d[1] = OFF[1];
        d[2] = RigEye.worldZ(OFF, bodyYaw);
    }

    /** lq-440 E: {@link #worldOffset(float, float, float, double[])} for a neck pitch on a body that leans as the canon clip says at look {@code leanLookDeg} ({@link RigEye#offset(float, float, float, float, float[])}). */
    public static void worldOffset(float neckPitchDeg, float yawRelDeg, float bodyYawDeg, float leanLookDeg, double[] d) {
        RigEye.offset(neckPitchDeg, yawRelDeg, leanLookDeg, 1F, OFF);
        d[0] = RigEye.worldX(OFF, bodyYawDeg);
        d[1] = OFF[1];
        d[2] = RigEye.worldZ(OFF, bodyYawDeg);
    }

    /**
     * lq-440 part D: {@link #worldOffset(Entity, float, double[])} on plain numbers (head pitch, head-minus-body yaw, body yaw, degrees), so the
     * own-body draw's test reaches the one function the camera mixin uses.
     */
    public static void worldOffset(float pitchDeg, float yawRelDeg, float bodyYawDeg, double[] d) {
        RigEye.offset(pitchDeg, yawRelDeg, OFF);
        d[0] = RigEye.worldX(OFF, bodyYawDeg);
        d[1] = OFF[1];
        d[2] = RigEye.worldZ(OFF, bodyYawDeg);
    }
}
