package dev.movingcastle.castlelib.client.rig;

import org.joml.Matrix3f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;

/**
 * The own view turns with the head in a roll (castle-lib 0.9.6.3, combat executive order 2026-12-11 on the USER's answer "Tumble with the head").
 * DECIDED(own-view-follows-head-orientation, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)): scope DECIDED by the USER 2026-12-11, whole-body tumbles only (flagged clips: the rolls now; knockdowns,
 * falls and getting up when they exist); sprint, walk, flinches and attacks never turn the view. DECIDED(roll-look-solve-aside, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)).
 *
 * <p>Two jobs, both for a clip that carries {@code "view_follows_head": true} (the dodge rolls) and both only while it plays:
 * <ol>
 *   <li><b>Camera orientation.</b> The pose pass for the camera ({@link RigHeadEyeRecord} mode 1) hands the renderer's stack and the head part's angles to
 *       {@link #captureHead}; the head part's WORLD rotation is turned into the camera's rotation quaternion by matrix (never through yaw/pitch/roll, so
 *       the head pointing straight down or up has no pole), and {@code CameraEyeMixin} sets it on the camera, blended with the look's by the clip's head
 *       weight ({@link #applyToCamera}).</li>
 *   <li><b>The look solve stands aside.</b> {@link #lookWeight(double, double)}: 1 at clip tick 0 and at the clip's length, 0 from the end of the lead-in to
 *       the start of the recovery, linear between, times the clip's head weight. {@code RigPose} reads it per pose pass.</li>
 * </ol>
 * Client thread only; one static state; no allocation per frame; every call is a field read when no flagged clip plays.
 */
public final class RollView {
    /** The clip marker where the lead-in ends (the generator writes it at the keys file's lead-in; tick may be a fraction). */
    public static final String TAKEOFF_MARKER = "castlelib:roll_takeoff";
    /** The clip marker where the recovery begins (the wall rule jumps there too). */
    public static final String RECOVERY_MARKER = "castlelib:roll_recovery";

    private RollView() {
    }

    /** The tick of marker {@code id} in {@code def}, or NaN when the clip has none. No allocation. */
    public static double markerTick(dev.movingcastle.castlelib.rig.anim.AnimClipDef def, String id) {
        var ms = def.markers();
        for (int i = 0; i < ms.size(); i++) if (id.equals(ms.get(i).id())) return ms.get(i).t();
        return Double.NaN;
    }

    // ---- the look weight (pure) ----

    /**
     * DECIDED(roll-look-solve-aside, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)): the share of the look solve left at {@code clipTick}: 1 at tick 0 and from {@code length} on, falling linearly to 0 at
     * {@code leadEnd} (the end of the lead-in), 0 until {@code recStart} (the start of the recovery), rising linearly to 1 at {@code length}. The three
     * times come from the clip (markers and length), fractions allowed. A NaN time (a clip without the markers): the solve is whole.
     */
    public static double lookWeight(double clipTick, double leadEnd, double recStart, double length) {
        if (Double.isNaN(leadEnd) || Double.isNaN(recStart) || !(length > recStart) || !(recStart >= leadEnd) || !(leadEnd > 0)) return 1.0;
        if (clipTick <= 0 || clipTick >= length) return 1.0;
        if (clipTick < leadEnd) return 1.0 - clipTick / leadEnd;
        if (clipTick <= recStart) return 0.0;
        return (clipTick - recStart) / (length - recStart);
    }

    /** {@link #lookWeight(double, double, double, double)} mixed by the clip's head weight (the clip's own blend in and out): no head weight, the solve is whole. */
    public static double lookWeight(double clipTick, double leadEnd, double recStart, double length, double headWeight) {
        return 1.0 - headWeight * (1.0 - lookWeight(clipTick, leadEnd, recStart, length));
    }

    /** The weight of a clip's own markers and length (see above). */
    public static double lookWeight(dev.movingcastle.castlelib.rig.anim.AnimClipDef def, double clipTick, double headWeight) {
        return lookWeight(clipTick, markerTick(def, TAKEOFF_MARKER), markerTick(def, RECOVERY_MARKER), def.length(), headWeight);
    }

    // ---- the pass state (one pose pass of one entity) ----

    /** The pass's sums over the playbacks of flagged clips: the head weights, and the look share each takes away ({@code 1 - lookWeight}). */
    private static double sumView = 0.0, sumLoss = 0.0;

    /** Start of a pose pass ({@code RigPose.afterSetupAnimBody}): no flagged clip yet. */
    public static void begin() {
        sumView = 0.0;
        sumLoss = 0.0;
    }

    /**
     * From {@code AnimPlayer.play} (third-person pass of a flagged clip): the camera's blend (the clip's head weight), and the look solve's weight of that
     * playback (already mixed by the head weight, {@code 1 - hw * (1 - ramp)}; 1 when the head is not carried by the body). Playbacks ACCUMULATE: the
     * view weight is {@code min(1, sum hw)}, the look weight {@code clamp01(1 - sum(1 - lw))} (the sum of what each takes from the solve). At a restart
     * the old playback is cut over the new one's blend-in, so a max/min would show about half for a tick where the whole is 1 / 0.
     */
    public static void note(double viewWeight, double lookWeight) {
        sumView += viewWeight;
        sumLoss += 1.0 - lookWeight;
    }

    /** The look solve's weight for this pass (1 = whole). */
    public static double lookWeight() {
        return Math.max(0.0, Math.min(1.0, 1.0 - sumLoss));
    }

    /** The camera's blend for this pass (0 = the look). */
    public static double viewWeight() {
        return Math.min(1.0, sumView);
    }

    // ---- the camera ----

    private static final Quaternionf HEAD_Q = new Quaternionf();
    private static final Quaternionf TARGET = new Quaternionf();
    private static final Matrix3f M = new Matrix3f();
    private static double camWeight;
    private static double camLook = 1.0;
    private static boolean camValid;

    /** The head of {@code Camera.setup}: this frame has no head orientation yet. */
    public static void frameStart() {
        camValid = false;
        camWeight = 0.0;
        camLook = 1.0;
    }

    /**
     * The head part's world rotation as the camera's rotation quaternion, into {@code out}. {@code stack} is the renderer's pose (stance yaw, the model flip
     * and scale, the root: every move the hooks put on it), the head part rotates by {@code rotateZYX(z, y, x)} as {@code ModelPart.translateAndRotate} does.
     * The camera looks along the head's forward ({@code -z} in model space), its up is the head's up ({@code -y}); the figure's scale is taken out; the result
     * comes from the rotation matrix directly. Pure.
     */
    public static Quaternionf headToCamera(Matrix4fc stackPose, float xRot, float yRot, float zRot, Quaternionf out) {
        Matrix3f m = new Matrix3f();
        return headToCamera(stackPose, xRot, yRot, zRot, out, m);
    }

    static Quaternionf headToCamera(Matrix4fc stackPose, float xRot, float yRot, float zRot, Quaternionf out, Matrix3f m) {
        m.set(stackPose).rotateZYX(zRot, yRot, xRot);
        float s = (float) Math.sqrt(m.m00() * m.m00() + m.m01() * m.m01() + m.m02() * m.m02()); // the figure's uniform scale (column 0's length)
        if (s > 1.0E-6F) m.scale(1F / s, 1F / s, 1F / s);
        // camera local axes: forwards (0,0,-1), up (0,1,0), left (-1,0,0) (vanilla Camera); head part axes: forward (0,0,-1), up (0,-1,0), left (1,0,0)
        // => camera x column = -(head x column), y column = -(head y column), z column = head z column
        m.scale(-1F, -1F, 1F); // M * diag(-1, -1, 1)
        return out.setFromNormalized(m);
    }

    /** From {@link RigHeadEyeRecord#capture} (mode 1, the pose for the camera, the local player): keeps the head's orientation when a flagged clip plays. */
    public static void captureHead(Matrix4fc stackPose, float xRot, float yRot, float zRot) {
        if (sumView <= 0.0) return;
        headToCamera(stackPose, xRot, yRot, zRot, HEAD_Q, M);
        camWeight = viewWeight();
        camLook = lookWeight(); // for the crosshair: read later in the frame, when another entity's pass has reset the sums
        camValid = true;
    }

    /** True when this frame's camera takes the head's orientation (a flagged clip plays and the pose for the camera recorded it). */
    public static boolean cameraActive() {
        return camValid && camWeight > 0.0;
    }

    /**
     * {@code CameraEyeMixin}: sets {@code rotation} (the camera's own quaternion, the look's) to the head's, blended by the clip's head weight (a slerp
     * through the short way; the weight is 1 for the clip's whole length). Returns true when it changed.
     */
    public static boolean applyToCamera(Quaternionf rotation) {
        if (!cameraActive()) return false;
        if (keepLevel()) return false; // the client option "keep my view level in rolls": the orientation stays on the look (the eye's position still follows the head)
        TARGET.set(rotation).slerp(HEAD_Q, (float) camWeight);
        rotation.set(TARGET);
        LAST.set(rotation); // kept for the ease out
        lastValid = true;
        exitStart = Double.NaN;
        return true;
    }

    /**
     * The camera orientation {@link #applyToCamera} will set, without setting it: {@code lookRotation} (the look's) slerped to the head's by this frame's
     * weight, into {@code out}. Returns false when the head does not drive this frame ({@code out} untouched). Step B: the near plane's clearance reads it
     * before the camera's own rotation is written.
     */
    public static boolean previewBlend(Quaternionf lookRotation, Quaternionf out) {
        if (!cameraActive()) return false;
        orientation(lookRotation, HEAD_Q, camWeight, keepLevel(), out);
        return true;
    }

    /**
     * PROVISIONAL(roll-view-level-option) (USER card 2026-12-11, "Yes, off by default"): the camera's orientation in a flagged clip, pure: the look's
     * quaternion slerped to the head's by {@code weight}, or the look's own when {@code level} (the client option {@code keep_view_level}). Into {@code out}.
     */
    public static Quaternionf orientation(Quaternionf look, Quaternionf head, double weight, boolean level, Quaternionf out) {
        out.set(look);
        if (!level) out.slerp(head, (float) weight);
        return out;
    }

    /** The client option "keep my view level in rolls" (off by default): one volatile read. */
    public static boolean keepLevel() {
        return keepLevel;
    }

    private static volatile boolean keepLevel;

    /** Set by {@code AnimClientConfig} when the config loads or reloads (kept here so this class never loads the config screen's client classes). */
    public static void keepLevel(boolean on) {
        keepLevel = on;
    }

    // ---- the crosshair (USER card 2026-12-11, "Hide it while tumbling") ----

    /**
     * The vanilla crosshair's alpha, pure: {@code 1 - turn}, where {@code turn} is how far the own view is turned off the look (0 outside a roll, 1 between the
     * clip's markers, ramping over the lead-in and the recovery); always 1 with the level option on (the view never leaves the look then).
     */
    public static double crosshairAlpha(double turn, boolean level) {
        if (level) return 1.0;
        return 1.0 - Math.max(0.0, Math.min(1.0, turn));
    }

    /**
     * The alpha for this frame's HUD: the local player's camera pass noted how far the look solve stands aside ({@code 1 - lookWeight}, the same ramp as
     * the head leaves the look); 1 when no flagged clip drives the camera this frame. Read by {@code RollCrosshair}.
     */
    public static double crosshairAlpha() {
        return crosshairAlpha(cameraActive() ? 1.0 - camLook : 0.0, keepLevel());
    }

    // ---- the ease out: the head's orientation stops applying (death, dying, a stale record, the eye path ending) ----

    private static final Quaternionf LAST = new Quaternionf();
    private static boolean lastValid;
    private static double exitStart = Double.NaN;

    /**
     * When the head's orientation applied last frame and not this one, {@code rotation} (the look's) is slerped from the last applied quaternion to the look
     * over {@link RigHeadEyeRecord#SWITCH_TICKS} (the length the eye position's ease uses), so the camera never snaps. {@code nowTicks} is game ticks with the
     * partial. Returns true when it changed {@code rotation}. No allocation.
     */
    public static boolean easeOut(Quaternionf rotation, double nowTicks) {
        if (!lastValid) return false;
        if (Double.isNaN(exitStart) || nowTicks < exitStart) exitStart = nowTicks;
        double t = (nowTicks - exitStart) / RigHeadEyeRecord.SWITCH_TICKS;
        if (t >= 1.0) {
            lastValid = false;
            return false;
        }
        TARGET.set(LAST).slerp(rotation, (float) smooth(t));
        rotation.set(TARGET);
        return true;
    }

    /** Forgets the held orientation (third person, a new session). */
    public static void easeOutReset() {
        lastValid = false;
        exitStart = Double.NaN;
    }

    /** Smoothstep 0..1 (pure). */
    public static double smooth(double t) {
        double c = Math.max(0.0, Math.min(1.0, t));
        return c * c * (3.0 - 2.0 * c);
    }
}
