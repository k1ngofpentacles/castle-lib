package dev.movingcastle.castlelib.rig.anim;

/**
 * Canon motions M1: inertialization at clip handovers (Bollo, GDC 2018 "Inertialization: High-Performance Animation Transitions in
 * 'Gears of War'"; SIGGRAPH 2017 "High Performance Animation in Gears of War 4"). Pure, common, allocation free per frame.
 *
 * <p>When a group changes hands (a start that claims it, a cut, a stop), the difference between the old output and the new mix is
 * kept as an offset with a velocity and an acceleration, and the offset decays to 0 with a quintic that ends at zero velocity and
 * zero acceleration at {@code t1}. Output = mix + offset(t). The weights of {@link AnimStack} stay as they are; this removes the
 * velocity jump the weight ramps leave at a handover.
 *
 * <p>Time is in ticks (a double the caller supplies); values and velocities are in the channel's own unit and per tick.
 */
public final class AnimInertia {
    /** Per-entity, per-view channel slots (an entity animates a few dozen channels at most). */
    public static final int CAPACITY = 64;
    /** Smallest decay length (ticks). */
    public static final double MIN_T1 = 1.0E-3;
    /** |x0| below this fraction of |v0| * t1 counts as "position continuous": the offset is carried by the velocity alone. */
    private static final double VELOCITY_DRIVEN = 0.1;
    /** A velocity difference below this fraction of the larger of the two speeds is not a kink (see {@code settle}). */
    private static final double KINK_FRACTION = 0.25;
    /**
     * The peak of the quintic with x0 = 0, a0 = 0 is {@code PEAK_FRACTION * v0 * t1}. With s = t / t1 the curve is
     * {@code v0 t1 (s - 6 s^3 + 8 s^4 - 3 s^5)}; its derivative {@code 1 - 18 s^2 + 32 s^3 - 15 s^4 = (s - 1)^2 (1 + 2 s - 15 s^2)}
     * is 0 at s = 1/3 (the other roots: s = 1 double, s = -1/5), where the curve is {@code 48/243 = 16/81 = 0.1975}.
     */
    static final double PEAK_FRACTION = 16.0 / 81.0;
    /** Frames closer than this (ticks) are the same frame (several render passes of one frame). */
    private static final double SAME_FRAME = 1.0E-6;
    /** History older than this many ticks is stale (a gap in rendering): a handover then has no velocity to use. */
    private static final double STALE = 6.0;

    private AnimInertia() {
    }

    /**
     * The longest decay length {@code <= t1} whose quintic does not cross 0 (RECONSTRUCTED, not copied from the talk: Bollo's clamp
     * {@code t1 <= -5 x0 / v0} did not hold for this quintic when checked numerically (x0 1, v0 -4, a0 0 still dipped to -0.29), so
     * the length is shortened by a fifth at a time until 128 samples of the curve keep the sign of {@code x0}). Runs at a handover
     * only, allocation free; the loop ends at the {@link #MIN_T1} floor at the latest.
     */
    public static double clampT1(double x0, double v0, double a0, double t1) {
        double t = Math.max(MIN_T1, t1);
        if (x0 == 0) return t;
        for (int k = 0; k < 40 && t > MIN_T1; k++) {
            if (!crosses(x0, v0, a0, t)) return t;
            t = Math.max(MIN_T1, t * 0.8);
        }
        return t;
    }

    private static boolean crosses(double x0, double v0, double a0, double t1) {
        double sign = x0 > 0 ? 1 : -1, tol = 1.0E-6 * Math.abs(x0);
        for (int i = 1; i < 128; i++) {
            if (sign * offset(x0, v0, a0, t1, t1 * i / 128.0) < -tol) return true;
        }
        return false;
    }

    /**
     * The quintic offset at time {@code t} since the capture: {@code A t^5 + B t^4 + C t^3 + a0/2 t^2 + v0 t + x0} with the
     * coefficients that give x(t1) = x'(t1) = x''(t1) = 0. Beyond {@code t1} it is 0.
     */
    public static double offset(double x0, double v0, double a0, double t1, double t) {
        if (t >= t1) return 0;
        double t1s = t1 * t1;
        double a = -(a0 * t1s + 6 * v0 * t1 + 12 * x0) / (2 * t1s * t1s * t1);
        double b = (3 * a0 * t1s + 16 * v0 * t1 + 30 * x0) / (2 * t1s * t1s);
        double cc = -(3 * a0 * t1s + 12 * v0 * t1 + 20 * x0) / (2 * t1s * t1);
        return ((((a * t + b) * t + cc) * t + a0 / 2) * t + v0) * t + x0;
    }

    /** The derivative of {@link #offset} (per tick). */
    public static double velocity(double x0, double v0, double a0, double t1, double t) {
        if (t >= t1) return 0;
        double t1s = t1 * t1;
        double a = -(a0 * t1s + 6 * v0 * t1 + 12 * x0) / (2 * t1s * t1s * t1);
        double b = (3 * a0 * t1s + 16 * v0 * t1 + 30 * x0) / (2 * t1s * t1s);
        double cc = -(3 * a0 * t1s + 12 * v0 * t1 + 20 * x0) / (2 * t1s * t1);
        return (((5 * a * t + 4 * b) * t + 3 * cc) * t + a0) * t + v0;
    }

    /** One entity's channels for one view: fixed arrays, no allocation per frame. */
    public static final class Holder {
        private final int[] key = new int[CAPACITY];
        private final boolean[] used = new boolean[CAPACITY];
        // PROVISIONAL(dodge-roll-v1): a slot holding an angle in degrees that wraps at 360 (the root's rotations): every difference of two of its values is
        // taken to -180..180, so a handover out of a turned root decays the short way and a velocity is not read across the seam
        private final boolean[] wrapped = new boolean[CAPACITY];
        // final-output history (newest first) and the previous frame's mix
        private final double[] o0 = new double[CAPACITY], o1 = new double[CAPACITY], o2 = new double[CAPACITY];
        private final double[] ot0 = new double[CAPACITY], ot1 = new double[CAPACITY], ot2 = new double[CAPACITY];
        private final double[] mixPrev = new double[CAPACITY];
        private final int[] n = new int[CAPACITY];
        // the running decay
        private final boolean[] active = new boolean[CAPACITY], pending = new boolean[CAPACITY];
        private final double[] aStash =new double[CAPACITY], vStash = new double[CAPACITY], lenStash = new double[CAPACITY];
        private final double[] x0 = new double[CAPACITY], v0 = new double[CAPACITY], a0 = new double[CAPACITY], t1 = new double[CAPACITY], ts = new double[CAPACITY];
        // per group handover detection
        private final int[] sig = new int[6];
        // M1c: the blend floor of each group as last seen by observe, the group each slot belongs to (-1: unbound, the arm floor),
        // the output at the last handover (the start of the travel) and the travel of the pending handover
        private final double[] floorOf = {AnimStack.FLOOR_ARMS, AnimStack.FLOOR_ARMS, AnimStack.FLOOR_ARMS, AnimStack.FLOOR_ARMS, AnimStack.FLOOR_ARMS, AnimStack.FLOOR_ARMS};
        private final int[] grp = new int[CAPACITY];
        private final double[] anchor = new double[CAPACITY], travelStash = new double[CAPACITY];

        /** Tells the holder which group (index, as in {@link #observe}) a slot's channel belongs to, so its handover floor is known. */
        public void bind(int s, int groupIndex) {
            grp[s] = groupIndex;
        }

        /** The slot of a channel key, allocated when new; -1 when the table is full (that channel then goes without inertia). */
        public int slot(int k) {
            int free = -1;
            for (int i = 0; i < CAPACITY; i++) {
                if (used[i]) {
                    if (key[i] == k) return i;
                } else if (free < 0) free = i;
            }
            if (free < 0) return -1;
            used[free] = true;
            key[free] = k;
            n[free] = 0;
            wrapped[free] = false;
            grp[free] = -1;
            active[free] = false;
            pending[free] = false;
            return free;
        }

        /** Marks a slot as an angle in degrees whose differences wrap at 360 (see {@link #wrapped}). Set once, when the slot is bound. */
        public void markWrapped(int s) {
            wrapped[s] = true;
        }

        /** A difference of two values of slot {@code s}: to -180..180 for a wrapped slot. */
        private double diff(int s, double d) {
            return wrapped[s] ? dev.movingcastle.castlelib.rig.math.RigRootTurn.wrap(d) : d;
        }

        public boolean isUsed(int s) {
            return used[s];
        }

        public boolean isActive(int s) {
            return active[s];
        }

        public void release(int s) {
            used[s] = false;
            active[s] = false;
        }

        /** The current decay of a slot at {@code now} (0 when none): what {@link #step} adds. */
        public double offsetAt(int s, double now) {
            return active[s] ? offset(x0[s], v0[s], a0[s], t1[s], now - ts[s]) : 0;
        }

        /**
         * Compares the group's signature with the last frame's. Returns 0 when nothing changed hands, else the decay length for
         * the handover (the group's blend floor or the clips' blend length, whichever is longer). One group per call.
         */
        public double observe(AnimStack stack, int groupBit, double now) {
            int g = Integer.numberOfTrailingZeros(groupBit);
            int s = stack.signature(groupBit, now);
            if (s == sig[g]) return 0;
            sig[g] = s;
            floorOf[g] = AnimStack.floor(groupBit);
            return stack.handoverLength(groupBit, now);
        }

        /**
         * One frame of one channel: {@code mix} is the channel's value from the clips (before inertia), {@code handoverLen} is
         * what {@link #observe} returned for its group (0 for none). Returns the offset to add to the mix; the output the frame
         * shows is {@code mix + offset}. Calling it again with the same {@code now} (another render pass) repeats the answer.
         */
        public double step(int s, double mix, double now, double handoverLen) {
            boolean repeat = n[s] > 0 && Math.abs(now - ot0[s]) <= SAME_FRAME;
            if (n[s] > 0 && now < ot0[s] - SAME_FRAME) { n[s] = 0; pending[s] = false; active[s] = false; } // time went back (a new world): forget
            if (n[s] == 0) anchor[s] = mix; // the first frame of a channel: where its travel starts
            if (!repeat && pending[s]) settle(s, mix, now);
            if (!repeat && handoverLen > 0 && n[s] > 0 && now - ot0[s] <= STALE) capture(s, mix, now, handoverLen);
            double off = offsetAt(s, now);
            if (active[s] && !pending[s] && now - ts[s] >= t1[s]) active[s] = false;
            if (!repeat) {
                o2[s] = o1[s];
                ot2[s] = ot1[s];
                o1[s] = o0[s];
                ot1[s] = ot0[s];
                ot0[s] = now;
                if (n[s] < 3) n[s]++;
            }
            o0[s] = mix + off;
            mixPrev[s] = mix; // the next frame's capture reads this as "the mix a frame ago"
            return off;
        }

        private void capture(int s, double mix, double now, double len) {
            double dt = now - ot0[s];
            if (dt <= SAME_FRAME) return;
            double vOut = n[s] >= 2 && ot0[s] - ot1[s] > SAME_FRAME ? diff(s, o0[s] - o1[s]) / (ot0[s] - ot1[s]) : 0;
            double aOut = 0;
            if (n[s] >= 3 && ot1[s] - ot2[s] > SAME_FRAME) {
                double vPrev = diff(s, o1[s] - o2[s]) / (ot1[s] - ot2[s]);
                aOut = (vOut - vPrev) / (0.5 * (ot0[s] - ot2[s]));
            }
            // vOut is the velocity over the last interval (about its middle): bring it to the previous frame, then to now, with aOut
            double dtPrev = n[s] >= 2 ? ot0[s] - ot1[s] : 0;
            double vAtPrev = vOut + aOut * 0.5 * dtPrev;
            double xPred = o0[s] + vAtPrev * dt + 0.5 * aOut * dt * dt; // where the old trajectory would be now
            vOut = vAtPrev + aOut * dt; // its velocity now
            // The new mix's velocity cannot be seen on the handover frame itself (the frame before ran the old configuration), so the
            // velocity is settled one frame later ({@link #settle}); this frame only shows the position, x0 away from the new mix.
            x0[s] = diff(s, xPred - mix); // a wrapped slot: the short way round (PROVISIONAL(dodge-roll-v1))
            travelStash[s] = diff(s, xPred - anchor[s]); // what the output travelled since the last handover (or the first frame)
            anchor[s] = xPred;
            v0[s] = 0;
            a0[s] = 0;
            aStash[s] = aOut;
            vStash[s] = vOut;
            lenStash[s] = len;
            t1[s] = len;
            ts[s] = now;
            pending[s] = true;
            active[s] = true;
        }

        /** The frame after a handover: v0 = the old output's velocity minus the new mix's velocity (seen now), then the clamped t1. */
        private void settle(int s, double mix, double now) {
            pending[s] = false;
            double dt = now - ts[s];
            double vMix = dt > SAME_FRAME ? diff(s, mix - mixPrev[s]) / dt : 0; // the new mix's velocity, about the middle of this frame
            double vOld = vStash[s] + aStash[s] * 0.5 * dt; // the old velocity brought to the middle of this frame
            double dv = vOld - vMix;
            // A velocity difference that is small beside the speeds involved is a jump in acceleration read through a one-frame
            // difference (a weight ramp starting: its second derivative jumps), not a kink: left alone, the offset would add a bump of
            // a few degrees at 60 Hz where the mix was already smooth (cut test, 2026-12-05).
            v0[s] = Math.abs(dv) < KINK_FRACTION * Math.max(Math.abs(vOld), Math.abs(vMix)) ? 0 : dv;
            // The new mix's acceleration cannot be told from three samples that straddle the handover (the difference of the velocities
            // IS the kink), so it is taken to continue the old acceleration (the stored history extrapolated the old trajectory above):
            // the offset starts with no acceleration of its own. (Using the old acceleration as the offset's gave a 97 degree bump.)
            a0[s] = 0;
            // A start error that is small beside what the velocity difference will carry (the usual case: the weights keep the position
            // continuous) is estimation noise, not an offset to stay on one side of: no sign clamp then, or a noise-sized x0 of the wrong
            // sign would cut t1 to nothing and throw the velocity away (found 2026-12-05, the stop test).
            boolean velocityDriven = Math.abs(x0[s]) < VELOCITY_DRIVEN * Math.abs(v0[s]) * lenStash[s];
            t1[s] = velocityDriven ? Math.max(MIN_T1, lenStash[s]) : clampT1(x0[s], v0[s], a0[s], lenStash[s]);
            // M1c, carry never larger than the travel: when the offset carries on in the direction the channel had been travelling,
            // its peak (PEAK_FRACTION * |v0| * t1, derived at the constant) is held to the travel by shortening t1, not by a degree cap.
            // The blend floor of the group still holds (design line 59): a tiny travel may then still be exceeded.
            if (v0[s] * travelStash[s] > 0) {
                double bound = Math.abs(travelStash[s]) / (PEAK_FRACTION * Math.abs(v0[s]));
                double floor = grp[s] >= 0 ? floorOf[grp[s]] : AnimStack.FLOOR_ARMS;
                t1[s] = Math.min(t1[s], Math.max(floor, bound));
            }
            active[s] = Math.abs(x0[s]) > 1.0E-9 || Math.abs(v0[s]) > 1.0E-9;
        }
    }
}
