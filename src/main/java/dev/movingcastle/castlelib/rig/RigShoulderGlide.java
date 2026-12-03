package dev.movingcastle.castlelib.rig;

/**
 * Twist chain C, rebuilt in part F (user, 2026-12-03: the shoulders must recess into the torso). The arm pivot rides the
 * end of a clavicle of {@link #CLAVICLE_PX} turning about the sternoclavicular joint: protraction/retraction about the
 * vertical (px forward z = L sin pro) and elevation/depression about the front-back axis (px up y = L sin elev). The pivot
 * also moves IN toward the spine by {@code L (1 - cos pro cos elev)} ({@link #inwardPx}), which lets the shoulder recess
 * into the torso box; no collision test is made. Pure functions of the shoulder's anatomical angles (degrees), in px:
 * {@link #glide} forward (+) or back (-), {@link #up} the clavicle elevation that goes with a raised arm.
 */
public final class RigShoulderGlide {
    /** CALC from the player model: sternoclavicular joint at x = +-1, arm pivot at x = +-5. */
    public static final double CLAVICLE_PX = 4.0;
    /** SOURCE Neumann (sternoclavicular ranges): retraction 30, protraction 20, elevation 40, depression 8 degrees. */
    public static final double RETRACTION_DEG = 30, PROTRACTION_DEG = 20, ELEVATION_DEG = 40, DEPRESSION_DEG = 8;
    /** CALC: the ranges above in px on this model (L sin angle): back 2.0, forward 1.37, up 2.57, down 0.56. */
    public static final double BACK_LIMIT_PX = 2.0, FORWARD_LIMIT_PX = 1.37, UP_LIMIT_PX = 2.57, DOWN_LIMIT_PX = 0.56;
    /** CALC/SOURCE (rhythm V4): flexion where protraction starts and is whole (smoothstep), forward px. */
    public static final double FORWARD_FROM_DEG = 20, FORWARD_TO_DEG = 110;
    /** CALC: up to this much more forward with the arm across the body (flexion over 45, abduction below 0). */
    public static final double ACROSS_PX = 0.4, ACROSS_FLEX_FROM_DEG = 45, ACROSS_FLEX_TO_DEG = 90, ACROSS_ABD_DEG = 40;
    /** CALC: extension where the back coupling is whole, and its px (0 at 0 deg). */
    public static final double BACK_TO_DEG = -45, EXTENSION_BACK_PX = 1.4;
    /** CALC: arm drawn BEHIND the side plane while abducted (abduction 20..60, flexion 0..-30): the extra 0.6 px to the full 2.0. A T-pose gets none. */
    public static final double ABDUCT_BACK_FROM_DEG = 20, ABDUCT_BACK_TO_DEG = 60, ABDUCT_FLEX_TO_DEG = -30;
    /** SOURCE (scapulohumeral rhythm, V4): above this raise (larger of flexion and abduction) a third goes to the clavicle. */
    public static final double UP_FROM_DEG = 30;
    /** SOURCE Inman 1944 (clavicle elevates about 30-36 deg over a full raise) + CALC px: lift in px at a raise of 180, linear from 30. */
    public static final double UP_AT_180_PX = 1.8;

    private RigShoulderGlide() {
    }

    private static double smooth(double x, double from, double to) {
        double t = (x - from) / (to - from);
        t = Math.max(0.0, Math.min(1.0, t));
        return t * t * (3.0 - 2.0 * t);
    }

    /** Glide in px, + forward, - back, from shoulder flexion and abduction in degrees (negative flexion = extension). */
    public static double glide(double flexionDeg, double abductionDeg) {
        double fwd = FORWARD_LIMIT_PX * smooth(flexionDeg, FORWARD_FROM_DEG, FORWARD_TO_DEG);
        fwd += ACROSS_PX * smooth(flexionDeg, ACROSS_FLEX_FROM_DEG, ACROSS_FLEX_TO_DEG) * smooth(-abductionDeg, 0.0, ACROSS_ABD_DEG);
        double back = flexionDeg < 0 ? EXTENSION_BACK_PX * smooth(flexionDeg, 0.0, BACK_TO_DEG) : 0.0;
        double side = (BACK_LIMIT_PX - EXTENSION_BACK_PX) * smooth(abductionDeg, ABDUCT_BACK_FROM_DEG, ABDUCT_BACK_TO_DEG)
                * smooth(flexionDeg, 0.0, ABDUCT_FLEX_TO_DEG);
        back += side;
        return Math.max(-BACK_LIMIT_PX, Math.min(FORWARD_LIMIT_PX, fwd - back));
    }

    /** Clavicle elevation in px (>= 0) from shoulder flexion and abduction in degrees. */
    public static double up(double flexionDeg, double abductionDeg) {
        double raise = Math.max(flexionDeg, abductionDeg);
        return UP_AT_180_PX * Math.max(0.0, Math.min(1.0, (raise - UP_FROM_DEG) / (180.0 - UP_FROM_DEG)));
    }

    /** The lift added to a shrug of {@code shrugPx}, the total capped at the clavicle elevation limit. */
    public static double cappedTotal(double shrugPx, double upPx) {
        return Math.min(UP_LIMIT_PX, Math.max(0.0, shrugPx) + upPx);
    }

    /**
     * How far the pivot moves toward the spine, px, for the pivot at {@code forwardPx} (+ forward) and {@code upPx} (+ up)
     * from rest: {@code L (1 - cos pro cos elev)} with {@code sin pro = forward / L}, {@code sin elev = up / L}.
     */
    public static double inwardPx(double forwardPx, double upPx) {
        double sp = Math.max(-1.0, Math.min(1.0, forwardPx / CLAVICLE_PX));
        double se = Math.max(-1.0, Math.min(1.0, upPx / CLAVICLE_PX));
        return CLAVICLE_PX * (1.0 - Math.sqrt(1.0 - sp * sp) * Math.sqrt(1.0 - se * se));
    }
}
