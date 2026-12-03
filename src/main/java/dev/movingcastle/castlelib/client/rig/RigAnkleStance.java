package dev.movingcastle.castlelib.client.rig;

/**
 * lq-226 (user, 2026-12-03, "cap inward tilt in stance"): while the feet stand side by side, inversion stops before the
 * tilted foot crosses the midline deeper than it does at rest plus {@link #SLACK}; as the leg swings outward (hip
 * abduction) the cap rises, to the axis maximum once the feet are apart. Pure; mirrored by
 * {@code tools/rig/zones.py stance_inversion_cap}.
 *
 * <p>The foot's inner-bottom corner sits at {@code (hw, d)} from the ankle hinge ({@code hw} half width, {@code d} depth
 * below the hinge). With the leg turned outward by phi about its pivot and the foot tilted inward by alpha about the
 * hinge, its distance inward of the midline is {@code -pivot - H sin(phi) + R cos(alpha - delta - phi)}, R and delta the
 * corner's radius and angle about the hinge: it rises with alpha, so the cap is where it meets the limit. A closed form;
 * a few float ops per leg, no allocation.
 *
 * <p>Twist chain F (user ruling: one design philosophy, grounded in anatomical data): this cap is NOT a range limit. It is
 * a real contact (CALC): two feet side by side cannot pass through each other, and a real skeleton is blocked there too.
 * The inversion range itself (Mheducation inversion 30 / eversion 20) is read from joints.json; the generated page
 * {@code docs/design/castle-lib-rig-ranges.md} lists this under "contacts (real bodies collide here)".
 */
public final class RigAnkleStance {
    /** CODE: vanilla HumanoidModel leg pivots sit at x -1.9 (right) and +1.9 (left). */
    static final double PIVOT = 1.9;
    /** Px a foot may cross the midline beyond its rest crossing (card of 2026-12-03). */
    static final double SLACK = 0.05;
    /** Bare foot: the leg cube's half width and the sole's depth below the ankle hinge (hinge 10, sole 12). */
    static final double BARE = 2.0;
    /** Boots: the outer armour layer grows the cube by 1.0 on every side (CODE: LayerDefinitions outer deformation). */
    static final double BOOTS = 3.0;

    private RigAnkleStance() {
    }

    /**
     * Largest inversion in degrees for one foot.
     *
     * @param abductionDeg this leg's outward swing about z (hip zRot toward its own side, degrees)
     * @param hingePx      the ankle hinge height below the leg pivot
     * @param boots        the outer armour layer is worn: the foot is grown
     * @param maxDeg       the axis maximum, returned when nothing in range reaches the limit
     */
    public static double maxInversion(double abductionDeg, double hingePx, boolean boots, double maxDeg) {
        return maxInversion(abductionDeg, hingePx, boots, maxDeg, 0.0);
    }

    /** Knee hinge below the leg pivot (joints.json knee {@code hinge_px}). */
    static final double KNEE_PX = 6.0;
    /** Width of the fade (px of front-back gap) below the foot's length (chain E, user 2026-12-03). */
    static final double FADE_PX = 1.5;

    /** Front-back (z, forward negative) position of the ankle hinge from the leg's hip flexion and knee flexion, degrees. */
    public static double ankleZ(double hipFlexionDeg, double kneeFlexionDeg, double hingePx) {
        double f = Math.toRadians(hipFlexionDeg);
        double k = Math.toRadians(kneeFlexionDeg);
        return -KNEE_PX * Math.sin(f) + (hingePx - KNEE_PX) * Math.sin(k - f);
    }

    /** 0 = feet may meet (capped as before), 1 = the foot boxes are apart front to back, no cap. Smoothstep over the band. */
    public static double apartness(double zGapPx, boolean boots) {
        double len = boots ? 6.0 : 4.0;
        double t = (Math.abs(zGapPx) - (len - FADE_PX)) / FADE_PX;
        if (t <= 0.0) return 0.0;
        if (t >= 1.0) return 1.0;
        return t * t * (3.0 - 2.0 * t);
    }

    /** As the four-argument form, and the cap fades to {@code maxDeg} as the feet part front to back by {@code zGapPx}. */
    public static double maxInversion(double abductionDeg, double hingePx, boolean boots, double maxDeg, double zGapPx) {
        double cap = sideCap(abductionDeg, hingePx, boots, maxDeg);
        if (cap >= maxDeg) return maxDeg;
        double a = apartness(zGapPx, boots);
        return a <= 0.0 ? cap : cap + (maxDeg - cap) * a;
    }

    private static double sideCap(double abductionDeg, double hingePx, boolean boots, double maxDeg) {
        double half = boots ? BOOTS : BARE; // the cube is square about the hinge's foot: width and depth grow alike
        double r = half * Math.sqrt(2.0);
        double phi = Math.toRadians(abductionDeg);
        double limit = (half - PIVOT) + SLACK;
        double k = (limit + PIVOT + hingePx * Math.sin(phi)) / r;
        if (k >= 1.0) return maxDeg;
        double a = Math.toDegrees(Math.PI / 4.0 + phi - Math.acos(Math.max(-1.0, k)));
        return Math.min(maxDeg, Math.max(0.0, a));
    }
}
