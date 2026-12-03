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
