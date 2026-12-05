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
     * PROVISIONAL(eye-on-the-neck): the pitch upper hinge (atlanto-occipital joint), model px, z forward (behind the camera is negative), y above the
     * pivot. Anatomy: level with the eye (the ear canal) and about 8 cm behind it, about 3 px on this model; chief 2026-12-04, anatomy over the
     * card's 1/5 block estimate.
     */
    public static final float UP_Z_PX = -3.0F, UP_Y_PX = EYE_UP_PX;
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
        offset(player.getViewXRot(partial), yawRel, o);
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
