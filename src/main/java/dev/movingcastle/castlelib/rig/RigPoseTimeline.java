package dev.movingcastle.castlelib.rig;

/**
 * Rig P4a: the weight of one playing pose over time, pure. Times are in ticks (a double, so partial ticks work).
 * Weight 0..1: smoothstep up over {@code blendIn} from {@code start}, 1 for {@code hold} ticks (or until {@link #stop} for
 * a held pose), smoothstep down over {@code blendOut}. A stop during a ramp fades from the weight it had then.
 */
public final class RigPoseTimeline {
    private final double start;
    private final double blendIn;
    private final double hold;   // < 0 = held until stop
    private final double blendOut;
    private double stopAt = Double.NaN;
    private double stopWeight;
    private double stopLen;

    public RigPoseTimeline(double start, int blendIn, int hold, int blendOut) {
        this.start = start;
        this.blendIn = Math.max(0, blendIn);
        this.hold = hold;
        this.blendOut = Math.max(0, blendOut);
    }

    /** A pose held with no end until {@link #stop}. */
    public static RigPoseTimeline held(double start, int blendIn) {
        return new RigPoseTimeline(start, blendIn, -1, 0);
    }

    public static double smoothstep(double x) {
        double c = Math.max(0, Math.min(1, x));
        return c * c * (3 - 2 * c);
    }

    private double natural(double t) {
        double dt = t - start;
        if (dt < 0) return 0;
        if (dt < blendIn) return smoothstep(dt / blendIn);
        if (hold < 0) return 1;
        double o = dt - blendIn - hold;
        if (o <= 0) return 1;
        if (blendOut <= 0) return 0;
        return 1 - smoothstep(o / blendOut);
    }

    private boolean stopped() {
        return !Double.isNaN(stopAt);
    }

    /** Ends a held (or playing) pose at {@code t}, fading out over {@code blendOut} ticks. Later calls are ignored. */
    public void stop(double t, int blendOut) {
        if (stopped()) return;
        stopWeight = natural(t);
        stopAt = t;
        stopLen = Math.max(0, blendOut);
    }

    public boolean isStopped() {
        return stopped();
    }

    /** The weight at {@code t}, 0..1. */
    public double weight(double t) {
        double w = natural(t);
        if (stopped() && t >= stopAt) {
            double f = stopLen <= 0 ? 0 : 1 - smoothstep((t - stopAt) / stopLen);
            w = stopWeight * f;
        }
        return w;
    }

    /** True once the pose has finished (after its blend out, or after a stop's blend out). */
    public boolean expired(double t) {
        if (stopped() && t >= stopAt + stopLen) return true;
        return hold >= 0 && t >= start + blendIn + hold + blendOut;
    }

    /** {@code set} mode: the value after blending {@code cur} toward {@code deg} with weight {@code w}. */
    public static double blendSet(double cur, double w, double deg) {
        return cur + w * (deg - cur);
    }

    /** {@code set} mode as a delta for an add (the event clamps only what is added). */
    public static double setDelta(double cur, double w, double deg) {
        return w * (deg - cur);
    }

    /** {@code add} mode: the amount added. */
    public static double blendAdd(double w, double deg) {
        return w * deg;
    }
}
