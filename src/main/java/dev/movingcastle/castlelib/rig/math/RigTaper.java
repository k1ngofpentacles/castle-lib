package dev.movingcastle.castlelib.rig.math;

/**
 * 0.8.11 (lq-310): the slight narrowing of a limb toward its far end, as a pure profile of part-space y. Knots (y, r):
 * the real girth ratio r (girth over the limb root's girth) at the root end, at each hinge plane and at the far end,
 * linear between them (a seam hinge has two knots 2 x {@link RigMesh#SEAM_GAP} apart, the near ratio then the far one).
 * The drawn cross-section is the base cube scaled about the limb axis by {@code f(y) = 1 - slight x (1 - r(y))}; {@link
 * RigMesh#build} insets every ring at rest height y by {@code half extent x (1 - f(y))} on each side.
 *
 * <p>{@link #TAPER_SLIGHT_OVERRIDE} replaces the table's {@code slight} for live tuning (render-harness SKILL.md, "Live
 * pose tuning"); 0 = no narrowing. It is read when a mesh is built, never per frame: {@code RigCube} rebuilds its meshes
 * when {@link #overrideBits()} differs from the value it built with.
 */
public final class RigTaper {
    /** NaN = the table's {@code slight}. Any other value, clamped to [0, 1], replaces it for every limb. */
    public static final float[] TAPER_SLIGHT_OVERRIDE = {Float.NaN};

    private final float slight;
    private final float[] ys, rs;

    /** {@code ys} strictly increasing (part-space y, px), {@code rs} the ratio at each; {@code slight} the table's, in [0, 1]. */
    public RigTaper(float slight, float[] ys, float[] rs) {
        if (ys.length < 2 || ys.length != rs.length) throw new IllegalArgumentException("a taper needs two or more knots");
        for (int i = 0; i < ys.length; i++) {
            if (i > 0 && !(ys[i] > ys[i - 1])) throw new IllegalArgumentException("taper knots must increase in y");
            if (!(rs[i] > 0F)) throw new IllegalArgumentException("taper ratio must be above 0");
        }
        this.slight = slight;
        this.ys = ys.clone();
        this.rs = rs.clone();
    }

    /** The {@code slight} in force: the override if set, else the table's. */
    public float slight() {
        float o = TAPER_SLIGHT_OVERRIDE[0];
        float v = Float.isNaN(o) ? slight : o;
        return v < 0F ? 0F : (v > 1F ? 1F : v);
    }

    /** The override's bit pattern, for a cheap "has it changed" compare. */
    public static int overrideBits() {
        return Float.floatToIntBits(TAPER_SLIGHT_OVERRIDE[0]);
    }

    /** The real girth ratio at part-space {@code y} (clamped to the first and last knot). */
    public float ratio(float y) {
        int n = ys.length;
        if (y <= ys[0]) return rs[0];
        if (y >= ys[n - 1]) return rs[n - 1];
        int i = 1;
        while (ys[i] < y) i++;
        float t = (y - ys[i - 1]) / (ys[i] - ys[i - 1]);
        return rs[i - 1] + (rs[i] - rs[i - 1]) * t;
    }

    /** The drawn scale of the cross-section at {@code y}: 1 = full, below 1 = narrower. */
    public float factor(float y) {
        return 1F - slight() * (1F - ratio(y));
    }

    /** The knot count (tests). */
    public int knots() {
        return ys.length;
    }

    public float knotY(int i) {
        return ys[i];
    }

    public float knotRatio(int i) {
        return rs[i];
    }

    /** The table's {@code slight}, ignoring the override. */
    public float tableSlight() {
        return slight;
    }
}
