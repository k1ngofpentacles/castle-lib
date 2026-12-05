package dev.movingcastle.castlelib.client.rig;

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
    /** The vertical angle (degrees below the horizontal) of the torso's top front edge from the level eye: atan(0.214 / 0.117), the nearest body edge. */
    public static final double TORSO_EDGE_BELOW_DEG = 61.3;
    /** Used instead of {@link #TORSO_EDGE_BELOW_DEG} while a posed carry arm is drawn: the arm can reach to the eye's level. */
    public static final double POSED_ARM_BELOW_DEG = 0.0;

    private OwnBodyMath() {
    }

    /** {@code out = R x T(d)}: the pose-stack matrix that stands the renderer at the feet, {@code d} (world, blocks) the feet minus the camera. */
    public static Matrix4f frame(Matrix4f out, Quaternionf cameraRotation, double dx, double dy, double dz) {
        return out.rotation(cameraRotation.conjugate(new Quaternionf())).translate((float) dx, (float) dy, (float) dz);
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
}
