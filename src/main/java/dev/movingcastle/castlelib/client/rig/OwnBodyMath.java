package dev.movingcastle.castlelib.client.rig;

import net.minecraft.core.Direction;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * lq-440 part D, PROVISIONAL(own-body-look-down): the pure half of the own-body draw ({@link OwnBodyDraw}). JOML only, so the headless tests reach it.
 *
 * <p>The hand pass's pose stack, once the vanilla view effects are on it (bobHurt, bobView), is eye space: {@code GameRenderer.renderItemInHand}
 * (:933-941) starts it at {@code R^-1} and the model-view matrix {@code R} cancels it, with {@code R = conjugate(camera.rotation())}, the world
 * pass's own matrix (:1266). A thing at world offset {@code d} from the camera therefore sits at {@code R x T(d)} on that stack. The entity renderer
 * then adds the body's own frame (yaw, the model flip, the 1.501 drop), so a body-frame point lands where the body is, seen from the camera.
 * {@code d} is the feet minus the camera position the world pass used (the moved eye included): the camera is the one source of where the eye is.
 */
public final class OwnBodyMath {
    /** Blocks per model pixel on the player: 1/16 block, times the player renderer's 0.9375 scale. */
    public static final double BLOCKS_PER_PX = 0.9375 / 16.0;
    /**
     * lq-440 D1c (USER :912 "Anatomical eye"), PROVISIONAL(own-body-look-down): how far back, in model pixels, the own body is drawn in first person
     * only, along its facing, so the eye (the head's centre, z = 0) sits over the front of the chest (the torso is 4 px deep, its front plane 2 px
     * ahead of the eye). UNSOURCED: no anthropometric figure for the horizontal eye to chest-front distance could be checked here (no web access, and the
     * store holds none; docs/scouting/human-fov-own-limbs.md lists only unchecked figures). 2 px is the ruling's value. If a source is found:
     * px = distance_m / 0.05625 (the model is 1.8 m for 32 px, so 1 px = 56.25 mm). A parity exception for the
     * first-person body draw only: aim, reach, the camera, {@code RigEye}, projectiles and third person do not use it.
     */
    public static final double EYE_BACK_PX = 2.0;
    /** {@link #EYE_BACK_PX} in blocks. */
    public static final double EYE_BACK_BLOCKS = EYE_BACK_PX * BLOCKS_PER_PX;
    /** The torso's front plane ahead of the eye before the offset, in px (half the torso's 4 px depth), and the jacket's grow. */
    public static final double TORSO_FRONT_PX = 2.0, JACKET_GROW_PX = 0.25;
    /** The torso's top, below the eye, in blocks (the old bound's 0.214: 3.65 px). */
    public static final double TORSO_TOP_BELOW_EYE_BLOCKS = 0.214;
    /**
     * The vertical angle (degrees below the horizontal) of the nearest body edge from the level eye: the jacket's top front edge, after the offset.
     * Before D1c: atan(0.214 / 0.117) = 61.3. Now the jacket's front plane is {@code (2 + 0.25 - EYE_BACK_PX)} px ahead of the eye and the top face
     * is left out, so the chest shows from nearly straight down: atan((0.214 - 0.25 px) / (0.25 px)) = 85.8 degrees.
     */
    public static final double TORSO_EDGE_BELOW_DEG = Math.toDegrees(Math.atan2(TORSO_TOP_BELOW_EYE_BLOCKS - JACKET_GROW_PX * BLOCKS_PER_PX,
            (TORSO_FRONT_PX + JACKET_GROW_PX - EYE_BACK_PX) * BLOCKS_PER_PX));
    /** Used instead of {@link #TORSO_EDGE_BELOW_DEG} while a posed carry arm is drawn: the arm can reach to the eye's level. */
    public static final double POSED_ARM_BELOW_DEG = 0.0;

    private OwnBodyMath() {
    }

    /** {@code out = R x T(d)}: the pose-stack matrix that stands the renderer at the feet, {@code d} (world, blocks) the feet minus the camera. */
    public static Matrix4f frame(Matrix4f out, Quaternionf cameraRotation, double dx, double dy, double dz) {
        return out.rotation(cameraRotation.conjugate(new Quaternionf())).translate((float) dx, (float) dy, (float) dz);
    }

    /**
     * {@link #frame} with the body moved back by {@link #EYE_BACK_BLOCKS} along its facing: the feet's world offset {@code d} plus the backward unit
     * times the offset ({@code (sin yaw, -cos yaw)}, the opposite of the forward {@code (-sin yaw, cos yaw)}, for the body yaw in degrees). Every part,
     * the arms and the held item move with it: they are drawn in the body's frame.
     */
    public static Matrix4f frameBack(Matrix4f out, Quaternionf cameraRotation, double dx, double dy, double dz, double bodyYawDeg) {
        return frameBack(out, cameraRotation, dx, dy, dz, bodyYawDeg, 0.0);
    }

    /**
     * lq-440 E, PROVISIONAL(look-down-lean): {@link #frameBack(Matrix4f, Quaternionf, double, double, double, double)} for a trunk leaned
     * {@code leanDeg} forward. The offset is the trunk's own "back": on a leaned trunk that points back and up, so the body moves back by
     * {@code cos(lean)} and up by {@code sin(lean)} of {@link #EYE_BACK_BLOCKS}. The eye then stays over the chest front as it is at 60 down
     * (USER :919: the own view up to 60 is the reference), whatever the lean.
     */
    public static Matrix4f frameBack(Matrix4f out, Quaternionf cameraRotation, double dx, double dy, double dz, double bodyYawDeg, double leanDeg) {
        double yaw = Math.toRadians(bodyYawDeg), lean = Math.toRadians(leanDeg);
        double back = Math.cos(lean) * EYE_BACK_BLOCKS, up = Math.sin(lean) * EYE_BACK_BLOCKS;
        return frame(out, cameraRotation, dx + Math.sin(yaw) * back, dy + up, dz - Math.cos(yaw) * back);
    }

    /**
     * False when no part of the body can be inside a picture of vertical field of view {@code vfovDeg} looking {@code pitchDeg} down (negative up):
     * the picture's lower edge is {@code pitch + vfov/2} below the horizontal, and the nearest body edge is {@code edgeBelowDeg} below it.
     */
    public static boolean maybeInView(double pitchDeg, double vfovDeg, boolean posedArm) {
        return pitchDeg + vfovDeg / 2.0 >= (posedArm ? POSED_ARM_BELOW_DEG : TORSO_EDGE_BELOW_DEG);
    }

    /** The switch's answer for one hand: the old view-space arm is replaced by the body's arm only while the body draw is on and the hand is posed. */
    public static boolean armReplaced(boolean ownBodyOn, boolean posed) {
        return ownBodyOn && posed;
    }

    /**
     * lq-440 D1c, PROVISIONAL(own-body-look-down): the faces of the torso and jacket cubes that the own-body draw leaves out. They are the ones
     * only an eye inside the torso's footprint could see: the top (vanilla's DOWN polygon, the one at the cube's minimum y, which is the visible
     * top: the model is drawn flipped), the bottom, the back and both sides. Entity skin render types do not cull back faces (entityCutoutNoCull),
     * so a face seen from its inside would be drawn as a wall inside the body; only the front stays.
     */
    public static final java.util.Set<Direction> OWN_VIEW_DROPPED = java.util.Collections.unmodifiableSet(
            java.util.EnumSet.of(Direction.DOWN, Direction.UP, Direction.SOUTH, Direction.EAST, Direction.WEST));

    /** The faces a cube of part {@code zonePart} draws: all of {@code faces}, or without {@link #OWN_VIEW_DROPPED} for the torso and jacket while the own body is drawn. */
    public static java.util.Set<Direction> facesFor(java.util.Set<Direction> faces, boolean ownBodyDrawing, String zonePart) {
        if (!ownBodyDrawing || !isTorsoPart(zonePart)) return faces;
        java.util.EnumSet<Direction> out = java.util.EnumSet.noneOf(Direction.class);
        out.addAll(faces);
        out.removeAll(OWN_VIEW_DROPPED);
        return out;
    }

    /** The parts whose faces the own-body draw filters. */
    public static boolean isTorsoPart(String zonePart) {
        return "body".equals(zonePart) || "jacket".equals(zonePart);
    }
}
