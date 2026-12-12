package dev.movingcastle.castlelib.rig.anim;

/**
 * The held poses' live arm rows (combat slice; DECIDED(look-follows-at-once, USER 2026-12-12, Follow the head at once)). Pure, common, no entity: the client's
 * SliceLive feeds it the drawn look. The output is {@link HeadKeys.Blender#blend} at the look of this very frame (no smoothing of the look), except for the
 * few ticks after a <b>switch</b>: a change of key set (helmet on or off, standing to moving) or of the mirror (a left-hander toggle), when the difference of the
 * old output and the new rows decays with the quintic of {@link AnimInertia} over {@link #SWITCH_TICKS}.
 *
 * <p>DECIDED(head-keys-switch-v0-zero, combat executive 2026-12-12): the offset starts at rest (v0 = 0): it is x0 = the old set at this frame's look, plus a
 * still decaying offset, minus the new rows; it decays with the quintic over {@link #SWITCH_TICKS}. Idle cost: none, it runs only when a bound clip is played.
 */
public final class LiveHeadBlend {
    /** PROVISIONAL(head-keys-switch-length): the ticks a switch takes to settle; the posture clips' own blend is 4. */
    public static final double SWITCH_TICKS = 4.0;

    private final HeadKeys.Blender blender = new HeadKeys.Blender();
    /** The blend at the drawn look, the output; at a switch: the old set's rows at this frame's look. */
    private final float[] raw = new float[HeadKeys.N], out = new float[HeadKeys.N], rawOld = new float[HeadKeys.N];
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

    /** The look yaw (unmirrored) of the last step. */
    public double lookYaw() {
        return lookYaw;
    }

    /** The look pitch of the last step. */
    public double lookPitch() {
        return lookPitch;
    }

    /**
     * PROVISIONAL(own-view-key-yaw), until the four fast looks down and the backstep are filmed again: true when a frame at render time {@code time} with this
     * look must be stepped: a later time, or the same time read at another look (a second view of the entity in the same frame that draws its head elsewhere,
     * the own view's camera yaw against the F5 view's or a mirror's yHeadRot lerp; or another chest turn). The same frame at the same look reuses {@link #out()}.
     */
    public boolean needsStep(double time, double yaw, double pitch) {
        return needsStep(time, yaw, pitch, false);
    }

    /**
     * {@link #needsStep(double, double, double)} for a pass that does not draw the arm the rows are for: {@code keepDrawn} true (the own view's hand pass
     * after the world pass drew the weapon arm on the own body this frame) keeps the output of this frame's drawn view whatever look this pass reads, so the
     * rows a blow starts from ({@code SliceLive.captureBlowStart} copies {@link #out()}) are the ones on the screen. A later time is stepped as always (no
     * view of this frame stepped yet).
     */
    public boolean needsStep(double time, double yaw, double pitch, boolean keepDrawn) {
        if (time > now + 1.0E-9) return true;
        return !keepDrawn && hasOut && Math.abs(time - now) <= 1.0E-9 && (yaw != lookYaw || pitch != lookPitch);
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
        if (switched) {
            // The old output carried to this frame: the OLD set at this look (the old arm follows the head at once too) plus its own decaying offset, if any.
            // The offset to the new rows follows from the same look; no velocity is carried.
            blender.blend(set, HeadKeys.gridYaw(lookYaw, left), lookPitch, rawOld);
            double pu = time - switchAt;
            boolean pd = decaying && pu < SWITCH_TICKS;
            for (int i = 0; i < HeadKeys.N; i++) {
                double prevOff = pd ? AnimInertia.offset(x0[i], v0[i], 0, SWITCH_TICKS, pu) : 0;
                x0[i] = rawOld[i] + prevOff - raw[i];
                v0[i] = 0; // DECIDED(head-keys-switch-v0-zero, combat executive 2026-12-12): the offset starts at rest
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
