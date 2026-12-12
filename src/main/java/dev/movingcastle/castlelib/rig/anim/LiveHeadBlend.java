package dev.movingcastle.castlelib.rig.anim;

/**
 * The held poses' live arm rows (combat slice; DECIDED(look-follows-at-once, USER 2026-12-12, Follow the head at once)). Pure, common, no entity: the client's
 * SliceLive feeds it the drawn look. The output is {@link HeadKeys.Blender#blend} at the look of this very frame (no smoothing of the look), except for the
 * few ticks after a <b>switch</b>: a change of key set (helmet on or off, standing to moving) or of the mirror (a left-hander toggle), when the difference of the
 * old output and the new rows decays with the quintic of {@link AnimInertia} over {@link #SWITCH_TICKS}.
 *
 * <p>The offset's start velocity is the offset's own: the old arm's change per tick (the old set, with the old hand, at the last frame's look and this
 * frame's, plus a still decaying offset's own velocity) minus the new rows' change per tick between the same two looks (the arm following a turn is not the
 * offset's speed, or the offset would overshoot by the arm's whole speed). Idle cost: none, it runs only when a bound clip is played.
 */
public final class LiveHeadBlend {
    /** PROVISIONAL(head-keys-switch-length): the ticks a switch takes to settle; the posture clips' own blend is 4. */
    public static final double SWITCH_TICKS = 4.0;

    private final HeadKeys.Blender blender = new HeadKeys.Blender();
    /** The blend at the drawn look, the output; at a switch: the new rows at the last frame's look, the old set's rows at this and the last frame's look. */
    private final float[] raw = new float[HeadKeys.N], out = new float[HeadKeys.N], rawPrev = new float[HeadKeys.N], rawOld = new float[HeadKeys.N],
            rawOldPrev = new float[HeadKeys.N];
    private final double[] x0 = new double[HeadKeys.N], v0 = new double[HeadKeys.N];
    private HeadKeys.KeySet set;
    private boolean left, hasOut, decaying;
    private double now = Double.NEGATIVE_INFINITY, switchAt, lookYaw, lookPitch;

    /** True once a frame has been stepped since the last {@link #clear}. */
    public boolean hasOut() {
        return hasOut;
    }

    /** The output rows of the last step (HeadKeys row order). */
    public float[] out() {
        return out;
    }

    /** Render time of the last step. */
    public double now() {
        return now;
    }

    /** Forget everything: the next step starts at the blend, no offset. */
    public void clear() {
        hasOut = false;
        decaying = false;
        set = null;
        now = Double.NEGATIVE_INFINITY;
    }

    /**
     * One frame at render time {@code time} (> {@link #now()}): {@code lookYaw} (head yaw against the body) and {@code lookPitch} are the DRAWN look, unmirrored;
     * {@code leftHanded} mirrors the yaw into the grid. Fills {@link #out()}.
     */
    public void step(HeadKeys.KeySet next, boolean leftHanded, double lookYaw, double lookPitch, double time) {
        double gy = HeadKeys.gridYaw(lookYaw, leftHanded);
        blender.blend(next, gy, lookPitch, raw);
        boolean switched = hasOut && (set != next || left != leftHanded);
        double d = time - now;
        if (switched) {
            // The old output carried to this frame: the OLD set at this look (the old arm follows the head at once too) plus its own decaying offset, if any.
            // The offset to the new rows, and its velocity, follow from the same two looks: no frame-to-frame differencing of the output, so a steep key
            // region or a long frame cannot fake a velocity.
            blender.blend(set, HeadKeys.gridYaw(lookYaw, left), lookPitch, rawOld);
            blender.blend(set, HeadKeys.gridYaw(this.lookYaw, left), this.lookPitch, rawOldPrev);
            blender.blend(next, HeadKeys.gridYaw(this.lookYaw, leftHanded), this.lookPitch, rawPrev);
            double pu = time - switchAt;
            boolean pd = decaying && pu < SWITCH_TICKS;
            double inv = d > 1.0E-6 ? 1.0 / d : 0;
            for (int i = 0; i < HeadKeys.N; i++) {
                double prevOff = pd ? AnimInertia.offset(x0[i], v0[i], 0, SWITCH_TICKS, pu) : 0;
                double prevOffVel = pd ? AnimInertia.velocity(x0[i], v0[i], 0, SWITCH_TICKS, pu) : 0;
                x0[i] = rawOld[i] + prevOff - raw[i];
                v0[i] = (rawOld[i] - rawOldPrev[i]) * inv + prevOffVel - (raw[i] - rawPrev[i]) * inv;
            }
            decaying = true;
            switchAt = time;
        }
        set = next;
        left = leftHanded;
        double u = time - switchAt;
        if (decaying && u >= SWITCH_TICKS) decaying = false;
        for (int i = 0; i < HeadKeys.N; i++) {
            double off = decaying ? AnimInertia.offset(x0[i], v0[i], 0, SWITCH_TICKS, u) : 0;
            out[i] = (float) (raw[i] + off);
        }
        this.lookYaw = lookYaw;
        this.lookPitch = lookPitch;
        now = time;
        hasOut = true;
    }
}
