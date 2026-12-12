package dev.movingcastle.castlelib.client.rig;

/**
 * DECIDED(roll-root-carries-ground, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)), DECIDED(cycle-root-carries-ground, USER 2026-12-12, It passes) (castle-lib 0.9.6.6): clips that carry their own height.
 *
 * <p>A clip with {@code "root_carries_ground": true} (the dodge rolls, the sprint cycles) has a {@code root.shift_y} row that already stands its figure on the
 * ground (the keys were solved with no leg contact), so the engine's leg ground contact ({@code RigPose.groundOffset}) would lower the figure a second time
 * (the sprint's stance soles under the ground by 0.4-1.3 px, its flight cancelled; the roll by 2-5 px). While such a clip plays, the contact is scaled by
 * {@code 1 - the summed weight of the flagged playbacks this pass}, the way {@code SneakWalk} scales it by {@code 1 - weight}: no step at a blend-in or a
 * blend-out, and a standing &lt;-&gt; sprint handover moves the contact smoothly.
 *
 * <p>The pass state is one sum, reset at the start of each pose pass ({@code RigPose.afterSetupAnimBody}) and added to by {@code AnimPlayer.play} for each
 * flagged playback (its weight on the root group, the group the height row belongs to). Client thread only; every call is a field read when no flagged clip
 * plays. {@code /castlelib anim groundflag on|off} (default on) makes the flag ignored, for the comparison film.
 */
public final class RigGroundFlag {
    private RigGroundFlag() {
    }

    private static volatile boolean enabled = true;
    private static double sum;

    /** The debug switch: {@code true} (default) honours the clips' flag, {@code false} ignores it (the leg contact stays whole). */
    public static void enabled(boolean on) {
        enabled = on;
    }

    public static boolean enabled() {
        return enabled;
    }

    /** Start of a pose pass: no flagged playback yet. */
    public static void begin() {
        sum = 0.0;
    }

    /** From {@code AnimPlayer.play}: a flagged clip's playback with weight {@code rootWeight} (0..1) on the root group. Ignored while the switch is off. */
    public static void note(double rootWeight) {
        if (enabled && rootWeight > 0.0) sum += rootWeight;
    }

    /** The share of the clips' own height in this pass, clamped to 0..1 (0 when no flagged clip plays or the switch is off). */
    public static double share() {
        return clamp(sum);
    }

    /** The factor the leg ground contact is multiplied by this pass: {@code 1 - share}. */
    public static double contactFactor() {
        return 1.0 - share();
    }

    /** Pure: {@code ground} (px) scaled by the factor for a summed flagged weight {@code summedWeight}. */
    public static float scale(float ground, double summedWeight) {
        return (float) (ground * (1.0 - clamp(summedWeight)));
    }

    private static double clamp(double v) {
        return v <= 0.0 ? 0.0 : Math.min(1.0, v);
    }
}
