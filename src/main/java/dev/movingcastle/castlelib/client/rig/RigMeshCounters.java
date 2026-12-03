package dev.movingcastle.castlelib.client.rig;

/**
 * Smooth joints part 5 (spec section 7, "Measured"): per-frame counts of rig mesh rebuilds, rig quads drawn and
 * nanoseconds spent inside the rig's bent compile. Static, plain longs, no allocation. {@link #endFrame()} (called once a
 * frame by whoever prints them: the rig debug dump, later) moves the running counts into the {@code last*} fields and
 * zeroes them; nothing else resets. Render thread only. The dump is expected to print {@link #lastRebuilds()},
 * {@link #lastQuads()} and {@link #lastNanos()} beside its existing frame line.
 */
public final class RigMeshCounters {
    private static long rebuilds, quads, nanos, splits;
    private static long lastRebuilds, lastQuads, lastNanos, lastSplits;

    private RigMeshCounters() {
    }

    /** One mesh rebuild (deform and normals) happened. */
    public static void rebuild() {
        rebuilds++;
    }

    /** One seat swing-twist split was made (part 6). */
    public static void split() {
        splits++;
    }

    public static long lastSplits() {
        return lastSplits;
    }

    public static long splits() {
        return splits;
    }

    /** {@code n} rig quads were written to the buffer. */
    public static void quads(int n) {
        quads += n;
    }

    /** {@code ns} nanoseconds were spent in one bent compile. */
    public static void nanos(long ns) {
        nanos += ns;
    }

    /** Closes the frame: the running counts become the {@code last*} values and restart from zero. */
    public static void endFrame() {
        lastRebuilds = rebuilds;
        lastQuads = quads;
        lastNanos = nanos;
        lastSplits = splits;
        splits = 0;
        rebuilds = 0;
        quads = 0;
        nanos = 0;
    }

    /** Zeroes everything (tests). */
    public static void clear() {
        rebuilds = quads = nanos = splits = 0;
        lastRebuilds = lastQuads = lastNanos = lastSplits = 0;
    }

    public static long rebuilds() {
        return rebuilds;
    }

    public static long quads() {
        return quads;
    }

    public static long nanos() {
        return nanos;
    }

    public static long lastRebuilds() {
        return lastRebuilds;
    }

    public static long lastQuads() {
        return lastQuads;
    }

    public static long lastNanos() {
        return lastNanos;
    }
}
