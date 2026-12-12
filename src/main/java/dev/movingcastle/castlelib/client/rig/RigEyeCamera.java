package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.client.anim.AnimClientConfig;
import dev.movingcastle.castlelib.rig.RigEye;
import dev.movingcastle.castlelib.rig.anim.AnimBodyView;
import net.minecraft.client.Minecraft;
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
        // PROVISIONAL(eye-at-the-face), chief's rule: under c80 with own_body on the camera is ALWAYS the face eye, whatever eye_on_neck says (the body is
        // drawn from where it is, so a camera on the head axis would sit 4 px behind its own face); eye_on_neck only governs today and squeeze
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
        OwnBodyDraw.beginFrame(); // the one gate of the frame starts shut
        if (detached || !(entity instanceof net.minecraft.client.player.LocalPlayer player) || entity != Minecraft.getInstance().player) return;
        if (!applies(entity) || AnimBodyView.ownView() != AnimBodyView.OwnView.C80 || !AnimClientConfig.ownBody()) return;
        RigHeadEyeRecord.nextCameraFrame();
        OwnBodyDraw.prePose(player, partial);
    }

    /** The camera left the eye-on-the-neck path (third person, a pose that does not apply): the posed-head source starts clean next time. */
    public static void notApplied() {
        RigHeadEyeRecord.reset();
    }

    /**
     * The camera's offset from vanilla's position {@code (bx, by, bz)} into {@code d}: with {@code own_body_view = c80}, {@code own_body} on and a
     * fresh record of the drawn head ({@link RigHeadEyeRecord}), the posed head's eye; otherwise {@link #worldOffset(Entity, float, double[])} (RigEye's
     * neck chain, exactly as before: {@code today} and {@code squeeze} never reach the record). A change of source is inertialized.
     */
    public static void cameraOffset(Entity entity, float partial, double bx, double by, double bz, double[] d) {
        worldOffset(entity, partial, d);
        double now = ((LivingEntity) entity).tickCount + partial;
        if (!(entity instanceof net.minecraft.world.entity.player.Player) || AnimBodyView.ownView() != AnimBodyView.OwnView.C80 || !AnimClientConfig.ownBody()) {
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
            // PROVISIONAL(eye-at-the-face): the fallback (F1, invisible, a cancelled render, no record) is the face eye too, so a fallback never slides the
            // camera 0.234 block back. Not for a corpse or a swimmer (their draw does not exist; RigEye's offset as before).
            if (!living.isDeadOrDying() && living.getSwimAmount(partial) < 0.01F) {
                source = 2; // its own source: the face term never switches on or off inside one source (a swim amount crossing 0.01 is an inertialized handover)
                float pitch = living.getViewXRot(partial), yaw = living.getViewYRot(partial);
                if (AnimClientConfig.eyeOnNeckEffective()) { // always true under c80 with the own body on (the head bows on the neck chain then)
                    // RigEye's chain, plus the face point 4 px forward along the look
                    net.minecraft.world.phys.Vec3 look = living.getViewVector(partial);
                    double face = dev.movingcastle.castlelib.rig.RigHeadEye.FACE_FORWARD_PX * RigEye.BLOCKS_PER_PX;
                    TARGET[0] += look.x * face;
                    TARGET[1] += look.y * face;
                    TARGET[2] += look.z * face;
                } else {
                    dev.movingcastle.castlelib.rig.RigHeadEye.faceOffsetFromVanilla(pitch, yaw, TARGET); // eye_on_neck off: RigEye's chain is not in d
                }
            }
        }
        RigHeadEyeRecord.inertialize(TARGET, source, now, d);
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
