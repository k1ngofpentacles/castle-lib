package dev.movingcastle.castlelib.rig.anim;

import javax.annotation.Nullable;

/**
 * PROVISIONAL(posture-swap-arm-rows), until the user sees a walking start on film: the rules of a stand/move swap of a live posture clip (the pure half,
 * so the headless tests twin the engine with the very functions it calls). The stopped old playback fades (stop x cut), so the successor writes the eight
 * key rows with the weight that keeps the swap chain's writers on the predecessor's un-stopped blend-in curve, the layer's other writers keeping their own share ({@link #keyRowWeight}, the curve from
 * {@link AnimStack#keyCurve}); the stopped old playback, which keeps stepping the live blend until it expires, steps it with the successor's set
 * ({@link #steer}), so the set switch runs from the swap's frame. Both hold only for a swap that {@link #isStandMoveSwap} accepts; the curve is a one-shot
 * {@link Ticket} that the successor playback takes at its start, so no later playback of the same clip (a reclaim restart) ever carries it. When the posture
 * ends or lowers inside the 4-tick set switch the steer is dropped, so the still-fading old playback steps the blend with its own set again and the switch
 * runs back toward the old set while both fade (continuous: the live blend inertializes it).
 */
public final class SliceSwap {
    private SliceSwap() {
    }

    /**
     * The weight a swap's successor writes one key row with; {@code keep} is the kept share of the swap CHAIN's earlier writers only (the first predecessor
     * and the successors carrying its curve, {@link AnimStack.Playback#ownCurve} and {@link AnimStack.Playback#keyCurve}), not of the whole layer.
     * <p>
     * Why the layer then draws what it drew without the swap: the key rows are set-mode lerps ({@code RigPoseTimeline.setDelta}: {@code row += (v - row) * w}),
     * written layer by layer and, within the layer, oldest playback first, so the successor (the newest, {@link AnimStack#start} appends it) writes last.
     * Every bound posture playback writes the same live value V on a key row ({@code SliceLive.apply} reuses one output per frame), and so does any other bound
     * posture writer of the layer outside the chain (the carry still fading after a raise, the high posture still fading after a lower: it is stopped and cut
     * by the chain's first playback). Lerps toward one value commute: if the row held B before the layer, after any set of them it is
     * {@code B*keep_all + V*(1 - keep_all)}, {@code keep_all = prod(1 - w_i)}, and {@code keep_all = keep_out * keep_chain} (the outside writers' and the
     * chain's products). Without the swap the first predecessor plays on un-stopped with weight K (its own blend-in, the curve), so its layer keeps
     * {@code keep_out*(1 - K)} and draws V with the share {@code 1 - (1 - w_out)(1 - K)}. With the swap, after the successor's lerp the layer keeps
     * {@code keep_out*keep_chain*(1 - w)}; asking for the same {@code keep_out*(1 - K)} gives {@code w = 1 - (1 - K)/keep_chain}: the outside writers' share
     * cancels, so only the chain's keep is tracked, and the layer's V share is what it was without the walk, neither the sag of the doubled fade nor a jump. (A
     * successor that pinned the whole layer's keep to 1 - K instead lost the outside writers' share: up to 0.19 of the span 1 tick after a raise.) With no
     * outside writer {@code keep_out = 1} and this is the chain's sum to K alone.
     * <ul>
     * <li>K = 1 (a predecessor drawn whole, or its blend-in complete): w = 1, the successor writes at its blend-in-free weight (the drawn-whole case, unchanged).</li>
     * <li>{@code keep <= 1 - K} (the chain's earlier writers already reach K, keep -> 0 included): w = 0, no division.</li>
     * <li>{@code fades}: the successor's own stop, end and cut fades ({@link AnimStack.Playback#weightAtOnce}): when the posture ends the rows follow its stop fade.</li>
     * <li>An outside writer that does not write V (a fading blow) does not commute with the chain's lerps; the chain still keeps exactly {@code 1 - K} of what it
     * finds, as it would un-stopped.</li>
     * </ul>
     */
    public static double keyRowWeight(double curve, double keep, double fades) {
        if (fades <= 0) return 0;
        double rest = 1 - curve;
        double w;
        if (rest <= 0) w = 1;
        else if (keep <= rest) w = 0;
        else w = 1 - rest / keep;
        return w * fades;
    }

    /** The value that steers the live blend: the swap's successor when there is one, else the playback's own. */
    public static <T> T steer(@Nullable T successor, T own) {
        return successor != null ? successor : own;
    }

    /**
     * A stand/move swap: both clips are bound posture clips (not blows) of the one held pose, and drawn for the same hand. Anything else (a raise or lower
     * between carry and high, a blow, a hand switch) is not one and keeps the engine's own handover.
     */
    public static boolean isStandMoveSwap(boolean oldBound, boolean newBound, boolean oldBlow, boolean newBlow, @Nullable String oldPose, @Nullable String newPose,
                                          boolean oldLeft, boolean newLeft) {
        return oldBound && newBound && !oldBlow && !newBlow && oldPose != null && oldPose.equals(newPose) && oldLeft == newLeft;
    }

    /** What one entity's last swap left: the successor that steers the blend, and a one-shot key-row curve for the playback it starts. */
    public static final class Ticket<T> {
        @Nullable
        private T succ;
        @Nullable
        private AnimStack.KeyCurve curve;

        /** A swap to {@code next} (null: not a stand/move swap, or the posture ended); {@code curve}: the predecessor's ({@link AnimStack#keyCurve}), null when it has none to continue. */
        public void note(@Nullable T next, @Nullable AnimStack.KeyCurve curve) {
            succ = next;
            this.curve = next != null ? curve : null;
        }

        /** The successor of the last swap, or null. */
        @Nullable
        public T succ() {
            return succ;
        }

        /** Taken once, by the playback that starts for {@code binding}: the curve only for the swap's own successor, else null. */
        @Nullable
        public AnimStack.KeyCurve take(T binding) {
            AnimStack.KeyCurve r = succ == binding ? curve : null;
            curve = null;
            return r;
        }
    }
}
