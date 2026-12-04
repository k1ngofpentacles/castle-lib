package dev.movingcastle.castlelib.client.anim;

import dev.movingcastle.castlelib.client.rig.RigMeshCounters;

/**
 * Animation batch 0 part E: the crowd bench's per-frame sampler. Names no client class (the tests load it on the server); the listeners
 * that call it live in {@link AnimCrowd}.
 *
 * <p>Off ({@link #ON} false, the default and the state outside a timed window): {@code RigPose.afterSetupAnim} pays that one boolean
 * test and nothing else (no {@code nanoTime}), and {@code RigCube} reads it once per bent compile beside the rig debug flag. On: the
 * nanoseconds inside {@code afterSetupAnim} are summed per frame ({@link #rig}), and at each frame start ({@link #frame}) the previous
 * frame is closed: its interval, the rig sum, the mesh nanoseconds and rebuilds counted since the last close, and how many humanoid bodies
 * went through the hook. {@link RigMeshCounters#endFrame()} is NOT called: the rig debug dump calls it, so the bench reads the running
 * counts and takes the difference (a reading below the last one means the dump closed a frame in between: the reading itself is the
 * frame's value). Values go into arrays allocated once when a run begins ({@link #CAP} frames: 20 s at 1000 fps), none per frame; a run
 * past the cap stops recording (reported by {@link #capped}). Render thread only.
 */
public final class AnimBench {
    /** The one flag the hot path reads. */
    public static boolean ON;
    /** 20 s at 1000 frames a second. */
    public static final int CAP = 20 * 1000;

    private static double[] rigMs, meshMs, rebuilds, frameMs, posed;
    private static int frames;
    private static boolean capped;
    private static long rigNs, lastFrameNs, prevMeshNs, prevRebuilds;
    private static int bodies;

    private AnimBench() {
    }

    /** Starts a timed window: allocates the arrays on first use and turns the timing on. */
    public static void begin() {
        if (rigMs == null) {
            rigMs = new double[CAP];
            meshMs = new double[CAP];
            rebuilds = new double[CAP];
            frameMs = new double[CAP];
            posed = new double[CAP];
        }
        frames = 0;
        capped = false;
        rigNs = 0;
        bodies = 0;
        lastFrameNs = 0;
        prevMeshNs = RigMeshCounters.nanos();
        prevRebuilds = RigMeshCounters.rebuilds();
        ON = true;
    }

    /** Ends the window; the recorded frames stay readable until the next {@link #begin}. */
    public static void end() {
        ON = false;
    }

    /** From {@code RigPose.afterSetupAnim} while {@link #ON}: one body took {@code ns}; {@code humanoid} when it was a humanoid model. */
    public static void rig(long ns, boolean humanoid) {
        rigNs += ns;
        if (humanoid) bodies++;
    }

    /** At the start of each rendered frame while a window runs: closes the previous frame (the first call only starts the clock). */
    public static void frame(long nowNs) {
        if (!ON) return;
        long mesh = RigMeshCounters.nanos(), rb = RigMeshCounters.rebuilds();
        if (lastFrameNs != 0L) {
            if (frames < CAP) {
                int k = frames++;
                frameMs[k] = (nowNs - lastFrameNs) / 1.0e6;
                rigMs[k] = rigNs / 1.0e6;
                meshMs[k] = (mesh >= prevMeshNs ? mesh - prevMeshNs : mesh) / 1.0e6;
                rebuilds[k] = rb >= prevRebuilds ? rb - prevRebuilds : rb;
                posed[k] = bodies;
            } else {
                capped = true;
            }
        }
        lastFrameNs = nowNs;
        rigNs = 0;
        bodies = 0;
        prevMeshNs = mesh;
        prevRebuilds = rb;
    }

    public static int frames() {
        return frames;
    }

    public static boolean capped() {
        return capped;
    }

    /** The window's statistics (empty window: zeros). */
    public static AnimBenchMath.Result result() {
        int n = frames;
        if (rigMs == null || n == 0) return new AnimBenchMath.Result(0, 0, 0, 0, 0, 0, 0, 0);
        return new AnimBenchMath.Result(n, AnimBenchMath.mean(rigMs, n), AnimBenchMath.p95(rigMs, n), AnimBenchMath.mean(meshMs, n),
                AnimBenchMath.mean(rebuilds, n), AnimBenchMath.mean(frameMs, n), AnimBenchMath.p95(frameMs, n), AnimBenchMath.mean(posed, n));
    }
}
