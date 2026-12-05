package dev.movingcastle.castlelib.rig;

/**
 * lq-440 part A, PROVISIONAL(eye-on-the-neck) (USER docs/showcase/decisions.md:858): where the eye is when the head pitches and turns.
 * The eye moves on arcs about the neck instead of staying put. Pure, common code (no client classes), so the server's reach checks and
 * projectile origins (parts B and C) can read the same function. Body frame: x right, y up, z forward, origin the neck pivot (model pixels,
 * 1/16 block on the model; the figure is drawn at {@link #FIGURE_SCALE}); the level-look eye is {@link #EYE_UP_PX} above the pivot on the
 * neck's axis (the designer's frame, docs/concepts/combat-own-view/body/frames.md:7-27).
 *
 * <p>The head is one rigid body on a chain of four hinges, applied to a point in this order:
 * <ol>
 * <li>pitch, the upper hinge (head nodding on the neck, Oc-C2: skull on atlas and axis) at {@link #UP_Z_PX}, {@link #UP_Y_PX}, taking
 * {@link #UPPER_PITCH} of the pitch;</li>
 * <li>pitch, the lower hinge (the neck bending, C2-C7) at the neck pivot, taking {@link #LOWER_PITCH};</li>
 * <li>yaw, the upper hinge (C1-C2, the axis the skull turns on) on the vertical through {@link #YAW_AXIS_Z_PX}, taking {@link #UPPER_YAW};</li>
 * <li>yaw, the lower hinge (C2-C7) on the neck's vertical axis, taking {@link #LOWER_YAW}.</li>
 * </ol>
 * The total rotation is pitch about x then yaw about y: the same as vanilla's head part ({@code xRot}, {@code yRot}, ModelPart order), so the
 * third-person head is vanilla's rotation plus a translation of the part's origin ({@link #headOriginPx}). The eye offset is the chain's
 * displacement of the level eye, scaled by {@link #FIGURE_SCALE}.
 *
 * <p>Shares (cited): flexion by segment, healthy adults, Zhong et al. 2026, Bone Joint Res 15(5):461-471 (Oc-C1 25.6, C1-C2 9.4, C2-C3 4.1,
 * C3-C4 8.6, C4-C5 10.4, C5-C6 8.6, C6-C7 5.0 degrees): upper Oc-C2 35.0, lower C2-C7 36.7 of 71.7, so 0.49 and 0.51. Axial rotation, Kang et al.
 * 2019, PLoS One 14(4):e0215357 (total 69.7, C1-C2 37.9, Oc-C1 3.9): upper 0.60, lower 0.40 (Zhong et al. put C1-C2 at 85% of rotation; Kang's is
 * used).
 *
 * <p>Placement (PROVISIONAL(eye-on-the-neck)): the model's head is an 8 px cube on the neck with the camera on the neck's axis (vanilla puts it
 * at the entity's x and z), 3.65 px above the pivot. The pitch upper hinge (atlanto-occipital joint) is level with the eye and 3 px behind it (about
 * 8 cm on a real head); chief 2026-12-04: anatomy wins over the 1/5 block estimate, so the eye moves about 0.07-0.13 block forward at pitch 90. The yaw upper axis is 3 px behind the camera (C1-C2
 * behind the eye), so the eye is 3 px in front of it. No allocation: out-params.
 */
public final class RigEye {
    /** The figure is drawn at this fraction of the model (frames.md). */
    public static final float FIGURE_SCALE = 0.9375F;
    /** Blocks per model pixel on the drawn figure. */
    public static final float BLOCKS_PER_PX = FIGURE_SCALE / 16F;
    /** The level-look eye above the neck pivot, model px (tools/rig/own_view.py:30). */
    public static final float EYE_UP_PX = 3.65F;
    /** Zhong et al. 2026: upper (Oc-C2) 35.0 and lower (C2-C7) 36.7 of the segment sum 71.7. */
    public static final float UPPER_PITCH = 35.0F / 71.7F, LOWER_PITCH = 36.7F / 71.7F;
    /** Kang et al. 2019: C1-C2 37.9 + Oc-C1 3.9 of 69.7 total is 0.60; the rest, 0.40. */
    public static final float UPPER_YAW = 0.60F, LOWER_YAW = 0.40F;
    /**
     * USER :1000 (Oc-C1, T5d; docs/showcase/decisions.md:1000): the pitch upper hinge moved from 3 px behind the eye, level with it, to the
     * anatomical Oc-C1 joint (T5d, option C mapping, logs/rig-blender/head-hinge.json): 2.9925 px forward and 0.0888 px up. The skull moves with
     * the pivot. At level the eye and the head box are unchanged (the hinge only shows when the head pitches).
     */
    public static final float OC_C1_FORWARD_PX = 2.9925F, OC_C1_UP_PX = 0.0888F;
    /**
     * USER :1000 (Oc-C1, T5d): the pitch upper hinge (atlanto-occipital joint), model px, z forward (behind the camera is negative), y above the
     * pivot: the old place (3 px behind the eye, level with it) plus the move above. The one source the camera, the reach, the third-person head
     * ({@link #headOriginPx}) and the own body read.
     */
    public static final float UP_Z_PX = -3.0F + OC_C1_FORWARD_PX, UP_Y_PX = EYE_UP_PX + OC_C1_UP_PX;
    /** PROVISIONAL(eye-on-the-neck): the yaw upper axis, z in model px (3 px behind the camera on the neck's axis). */
    public static final float YAW_AXIS_Z_PX = -3.0F;

    private RigEye() {
    }

    /**
     * Maps {@code p} (x right, y up, z forward, model px, the head's level-look place) through the chain in place.
     *
     * @param pitchDeg the head's pitch, positive looking down
     * @param yawDeg   the head's yaw relative to the body, positive turned to the player's right
     */
    public static void chainPx(float pitchDeg, float yawDeg, float[] p) {
        float up = UPPER_PITCH * pitchDeg, lo = LOWER_PITCH * pitchDeg;
        pitch(p, UP_Z_PX, UP_Y_PX, up);
        pitch(p, 0F, 0F, lo);
        yaw(p, YAW_AXIS_Z_PX, UPPER_YAW * yawDeg);
        yaw(p, 0F, LOWER_YAW * yawDeg);
    }

    private static void pitch(float[] p, float cz, float cy, float deg) {
        double r = Math.toRadians(deg), s = Math.sin(r), c = Math.cos(r);
        double z = p[2] - cz, y = p[1] - cy;
        p[2] = (float) (cz + z * c + y * s);
        p[1] = (float) (cy - z * s + y * c);
    }

    private static void yaw(float[] p, float cz, float deg) {
        double r = Math.toRadians(deg), s = Math.sin(r), c = Math.cos(r);
        double x = p[0], z = p[2] - cz;
        p[0] = (float) (x * c + z * s);
        p[2] = (float) (cz - x * s + z * c);
    }

    /**
     * The eye's offset from vanilla's eye point, body-relative, in blocks, into {@code out} (3: right, up, forward). Zero at pitch 0 and yaw 0.
     */
    public static void offset(float pitchDeg, float yawDeg, float[] out) {
        out[0] = 0F;
        out[1] = EYE_UP_PX;
        out[2] = 0F;
        chainPx(pitchDeg, yawDeg, out);
        out[1] -= EYE_UP_PX;
        out[0] *= BLOCKS_PER_PX;
        out[1] *= BLOCKS_PER_PX;
        out[2] *= BLOCKS_PER_PX;
    }

    // ---- lq-440 E, PROVISIONAL(look-down-lean) (USER docs/showcase/decisions.md:919-920): past 60 down the body leans over ----

    /** USER :920: the neck stops here, degrees down; steeper looks are a lean of the body. joints.json neck.flexion max 60 (Luttgens) agrees. */
    public static final float NECK_STOP_DEG = 60F;
    /**
     * USER :932: the lean stays small and comes late. The eyes turn down in the head for the first degrees past the neck's stop, and the body leans
     * only after that. ESTIMATE (look judge): 5 degrees, the most that keeps the chest's top edge under the picture at an 80 degree view (the
     * user's setting), reckoned from the D1c stills; past it the floating band (:919) comes back. Eyes leading the head: Wikipedia "Saccade".
     */
    public static final float EYE_SHARE_DEG = 5F;
    /** Where the lean starts: the neck's stop plus the eyes' share. */
    public static final float LEAN_START_DEG = NECK_STOP_DEG + EYE_SHARE_DEG;
    /** The lean at a look straight down: 90 minus {@link #LEAN_START_DEG}. The trunk is one box, so all of it is hip flexion (no spine share). */
    public static final float LEAN_MAX_DEG = 90F - LEAN_START_DEG;
    /** The hip line and the ankle line below the neck pivot, model px (the body cube is 12 px, the legs 12 px). */
    public static final float HIP_BELOW_NECK_PX = 12F, ANKLE_BELOW_NECK_PX = 24F;
    /**
     * ESTIMATE (look judge, no source opened): the legs tilt back about the ankles by this share of the lean, 8 degrees at the full 30, so the hips
     * go back as the trunk goes forward and the figure does not read as tipping over. Reckoned from the trunk, head and arms being about two thirds
     * of body mass (segment mass tables, from memory): a 30 degree lean with planted vertical legs moves the mass centre about 0.15 block forward,
     * to the toes; 8 degrees brings it back to about 0.06.
     */
    public static final float LEG_BACK_SHARE = 8F / 30F;
    /** The lean a look {@code pitchDeg} down asks for: 0 up to {@link #LEAN_START_DEG}, then one for one to {@link #LEAN_MAX_DEG}. */
    public static float leanFor(float pitchDeg) {
        float l = pitchDeg - LEAN_START_DEG;
        return l <= 0F ? 0F : Math.min(l, LEAN_MAX_DEG);
    }

    /** The neck's part of a look {@code pitchDeg} down on a body that can lean: the look itself up to {@link #NECK_STOP_DEG}, never more (USER :920). */
    public static float neckFor(float pitchDeg) {
        return Math.min(pitchDeg, NECK_STOP_DEG);
    }

    /** True when this player's steep looks are a lean: the eye is on the neck and the player stands on their own feet (not crouching, not riding). */
    public static boolean leans(net.minecraft.world.entity.player.Player player) {
        return active(player) && player.getPose() == net.minecraft.world.entity.Pose.STANDING && !player.isPassenger();
    }

    /** The neck's pitch of this player now: {@link #neckFor} of the look when the player {@link #leans}, the whole look otherwise (as before :920). */
    public static float neckDeg(net.minecraft.world.entity.player.Player player, float partial) {
        float pitchDeg = player.getViewXRot(partial);
        return leans(player) ? neckFor(pitchDeg) : pitchDeg;
    }

    /**
     * USER 2026-12-05 (look judge session): motions flow into one another, and crouching is a lean too. So the standing lean is built like the
     * game's own crouch: the head stays over the feet and the hips go back. This is how far the figure is set back for a lean, model px: the
     * forward travel the neck's base would have on planted feet (hip turn by lean plus back tilt, ankle turn back by the tilt).
     */
    public static float leanShiftPx(float leanDeg) {
        if (leanDeg == 0F) return 0F;
        float[] n = {0F, 0F, 0F};
        float back = leanDeg * LEG_BACK_SHARE;
        pitch(n, 0F, -HIP_BELOW_NECK_PX, leanDeg + back);
        pitch(n, 0F, -ANKLE_BELOW_NECK_PX, -back);
        return n[2];
    }

    /**
     * Carries a point of the upright figure through the lean, in place: model px, x to the side, y down from the neck's base, z back (the
     * renderer's model space). For a point fixed to the trunk. An arm keeps its own angles to the world under a lean ({@code RigLookLean.arms}),
     * so a point on an arm or on a carried item moves by its shoulder's travel only: {@link #leanArmPointPx}.
     */
    public static void leanPointPx(float[] p, float leanDeg) {
        if (leanDeg == 0F) return;
        double l = Math.toRadians(leanDeg), back = l * LEG_BACK_SHARE;
        double a = l + back, y = p[1] - HIP_BELOW_NECK_PX, z = p[2];
        double y1 = y * Math.cos(a) - z * Math.sin(a) + HIP_BELOW_NECK_PX - ANKLE_BELOW_NECK_PX, z1 = y * Math.sin(a) + z * Math.cos(a);
        p[1] = (float) (y1 * Math.cos(back) + z1 * Math.sin(back) + ANKLE_BELOW_NECK_PX);
        p[2] = (float) (-y1 * Math.sin(back) + z1 * Math.cos(back) + leanShiftPx(leanDeg));
    }

    /** A point on an arm or on what it carries, under a lean: moved by the travel of that arm's shoulder pivot ({@code shoulder}, model px), not turned. */
    public static void leanArmPointPx(float[] p, float[] shoulder, float leanDeg) {
        if (leanDeg == 0F) return;
        float[] s = {shoulder[0], shoulder[1], shoulder[2]};
        leanPointPx(s, leanDeg);
        p[1] += s[1] - shoulder[1];
        p[2] += s[2] - shoulder[2];
    }

    /**
     * {@link #offset(float, float, float[])} for a neck bent {@code neckPitchDeg} on a body leaned {@code leanDeg} forward: the eye rides the
     * neck's arcs, then turns with the trunk about the hip line by the lean plus the legs' back tilt, and the whole figure back about the ankle
     * line by that tilt, and the whole figure is set back by {@link #leanShiftPx}, so the eye drops but hardly travels forward. The view direction is not this function's: the look can be steeper than neck plus lean (the eyes' share).
     */
    public static void offset(float neckPitchDeg, float yawDeg, float leanDeg, float[] out) {
        out[0] = 0F;
        out[1] = EYE_UP_PX;
        out[2] = 0F;
        chainPx(neckPitchDeg, yawDeg, out);
        if (leanDeg != 0F) {
            float back = leanDeg * LEG_BACK_SHARE;
            pitch(out, 0F, -HIP_BELOW_NECK_PX, leanDeg + back);
            pitch(out, 0F, -ANKLE_BELOW_NECK_PX, -back);
            out[2] -= leanShiftPx(leanDeg); // the figure is set back by the neck base's travel: the head stays over the feet
        }
        out[1] -= EYE_UP_PX;
        out[0] *= BLOCKS_PER_PX;
        out[1] *= BLOCKS_PER_PX;
        out[2] *= BLOCKS_PER_PX;
    }

    /**
     * The lean of this player now, degrees: {@link #leanFor} of the view pitch while the player {@link #leans}, else 0. A pure function of the
     * look, the same on both sides: the camera, the reach, the pose and the own body all read it. No block check is needed: the eye does not
     * travel forward under a lean ({@link #leanShiftPx}).
     */
    public static float leanDeg(net.minecraft.world.entity.player.Player player, float partial) {
        float full = leanFor(player.getViewXRot(partial));
        return full > 0F && leans(player) ? full : 0F;
    }

    /** True when this player's eye is on the neck: the player's switch is on ({@link RigEyeSwitch}) and the body is upright under the head. */
    public static boolean active(net.minecraft.world.entity.player.Player player) {
        if (!RigEyeSwitch.isOn(player.getUUID())) return false;
        if (player.isSleeping() || player.isFallFlying() || player.isVisuallySwimming() || player.isAutoSpinAttack()) return false;
        net.minecraft.world.entity.Pose pose = player.getPose();
        return pose == net.minecraft.world.entity.Pose.STANDING || pose == net.minecraft.world.entity.Pose.CROUCHING;
    }

    /**
     * lq-440 part B: the one eye point the crosshair, the block and entity reach (both sides) and the aim-by-look hits start from. Vanilla's
     * {@code getEyePosition(partial)} plus {@link #offset} for this player's head pitch and head-minus-body yaw; vanilla's point when the eye is
     * off for this player or the body is not upright. {@code Entity.getEyePosition} itself is not changed (mob targeting and line of sight stay).
     */
    public static net.minecraft.world.phys.Vec3 eyePosition(net.minecraft.world.entity.player.Player player, float partial) {
        net.minecraft.world.phys.Vec3 v = player.getEyePosition(partial);
        if (!active(player)) return v;
        float[] o = new float[3];
        float bodyYaw = net.minecraft.util.Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
        float yawRel = net.minecraft.util.Mth.wrapDegrees(net.minecraft.util.Mth.rotLerp(partial, player.yHeadRotO, player.yHeadRot) - bodyYaw);
        offset(neckDeg(player, partial), yawRel, leanDeg(player, partial), o); // lq-440 E: the neck stops at 60, the eye goes with the leaning trunk
        return v.add(worldX(o, bodyYaw), o[1], worldZ(o, bodyYaw));
    }

    /**
     * lq-440 part C: the moved eye minus vanilla's eye at {@code partial}; {@link net.minecraft.world.phys.Vec3#ZERO} when not {@link #active}.
     * Player-aimed projectile spawns and casts add this to vanilla's eye-based origin (server uses 1.0).
     */
    public static net.minecraft.world.phys.Vec3 eyeShift(net.minecraft.world.entity.player.Player player, float partial) {
        if (!active(player)) return net.minecraft.world.phys.Vec3.ZERO;
        return eyePosition(player, partial).subtract(player.getEyePosition(partial));
    }

    /**
     * lq-440 part C: moves a just-built projectile that a {@code Player} owner threw by {@link #eyeShift}, the position and the old position (no
     * streak on the first frame). No-op for a non-player owner or a zero shift.
     */
    public static void shiftSpawn(net.minecraft.world.entity.Entity projectile, net.minecraft.world.entity.Entity owner) {
        if (!(owner instanceof net.minecraft.world.entity.player.Player player)) return;
        net.minecraft.world.phys.Vec3 d = eyeShift(player, 1.0F);
        if (d.x == 0.0 && d.y == 0.0 && d.z == 0.0) return;
        projectile.setPos(projectile.getX() + d.x, projectile.getY() + d.y, projectile.getZ() + d.z);
        projectile.xo = projectile.getX();
        projectile.yo = projectile.getY();
        projectile.zo = projectile.getZ();
        projectile.xOld = projectile.getX();
        projectile.yOld = projectile.getY();
        projectile.zOld = projectile.getZ();
    }

    /**
     * lq-440 part C: {@code Entity.pick(reach, 1.0F, false)} re-done from the shared eye (same ClipContext as vanilla Entity.java:1599-1604), for
     * castle-lib's own player aim rays. Vanilla's pick when the eye is not {@link #active}.
     */
    public static net.minecraft.world.phys.HitResult pick(net.minecraft.world.entity.player.Player player, double reach) {
        net.minecraft.world.phys.Vec3 from = eyePosition(player, 1.0F);
        net.minecraft.world.phys.Vec3 to = from.add(player.getViewVector(1.0F).scale(reach));
        return player.level().clip(new net.minecraft.world.level.ClipContext(from, to, net.minecraft.world.level.ClipContext.Block.OUTLINE,
                net.minecraft.world.level.ClipContext.Fluid.NONE, player));
    }

    /** The offset's world x for a body yaw (Minecraft degrees: yaw 0 faces +z, forward is (-sin, cos)); {@code o} from {@link #offset}. */
    public static double worldX(float[] o, float bodyYawDeg) {
        double r = Math.toRadians(bodyYawDeg);
        return -o[0] * Math.cos(r) - o[2] * Math.sin(r);
    }

    /** The offset's world z for a body yaw, see {@link #worldX}. */
    public static double worldZ(float[] o, float bodyYawDeg) {
        double r = Math.toRadians(bodyYawDeg);
        return -o[0] * Math.sin(r) + o[2] * Math.cos(r);
    }

    /**
     * The third-person head part's translation (model space: x to the player's left, y down, z back, model px) into {@code out} (3): where the
     * chain puts the part's origin (the neck pivot of the head) added to vanilla's rotation about it, so the part's eye lands where
     * {@link #offset} puts it. The part's rotation stays vanilla's {@code xRot = pitch}, {@code yRot = yaw}.
     */
    public static void headOriginPx(float pitchDeg, float yawDeg, float[] out) {
        out[0] = 0F;
        out[1] = 0F;
        out[2] = 0F;
        chainPx(pitchDeg, yawDeg, out);
        out[0] = -out[0];
        out[1] = -out[1];
        out[2] = -out[2];
    }
}
