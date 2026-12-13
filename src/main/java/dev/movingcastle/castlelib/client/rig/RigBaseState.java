package dev.movingcastle.castlelib.client.rig;

import net.minecraft.client.model.HumanoidModel;

/**
 * PROVISIONAL(idle-is-the-base): what the base pass (AnimPlayer.onBase) needs to know about the vanilla pose of the frame being drawn, and what it leaves for the
 * pose dump. Client thread only; a handful of statics, no allocation per frame (the dump text is built only while the dump is on).
 *
 * <p>The bob: vanilla's {@code AnimationUtils.bobModelPart} adds (xRot, zRot) to each arm in {@code setupAnim} (age = tickCount + partial in the drawn pass, 0 in the
 * first-person hand pass), except on an arm whose pose is SPYGLASS; {@code poseBlockingForearm} overwrites a blocking arm and with it the bob. The base's rest on
 * the shoulder's flexion and abduction channels is that bob, so the idle's recorded sway replaces it and is never added to it.
 */
public final class RigBaseState {
    /** The bob vanilla added this frame, radians: right xRot, right zRot, left xRot, left zRot (0 where none). */
    private static final float[] BOB = new float[4];
    private static float age;
    /** Dump: the idle's weight per group of the last base pass, the yield weight per arm, the rows' applied deltas (JSON members). */
    private static final double[] BASE_W = new double[6];
    private static final double[] YIELD = new double[2];
    private static boolean baseSeen;
    private static final StringBuilder ROWS = new StringBuilder(512);

    private RigBaseState() {
    }

    private static boolean goneRight, goneLeft;
    /** Round 2, R4: our third-person carry writer ({@code RigPose.poseCarriedItem}) posed this arm this frame (reset in {@link #begin}). */
    private static boolean carriedRight, carriedLeft;
    private static float frameAge;

    /** Called by RigPose after vanilla's setupAnim, before any Castle Lib arm pose: the frame's age (tickCount + partial; 0 in the hand pass). Two stores; the bob itself is computed only when asked. */
    static void begin(float age) {
        frameAge = age;
        goneRight = false;
        goneLeft = false;
        carriedRight = false;
        carriedLeft = false;
        baseSeen = false;
        if (ROWS.length() > 0) ROWS.setLength(0);
    }

    /** {@code poseBlockingForearm} overwrote this arm: vanilla's bob on it is gone. */
    static void bobGone(boolean right) {
        if (right) goneRight = true;
        else goneLeft = true;
    }

    /** {@code poseCarriedItem} posed this arm (third person): an absolute pose, so the base's arm rows yield on it. */
    static void carried(boolean right) {
        if (right) carriedRight = true;
        else carriedLeft = true;
    }

    /**
     * True when our carry writer poses this arm in the frame being drawn: third person, what {@code poseCarriedItem} recorded this frame; first person, what
     * {@link RigOwnCarryPose#carryingArm(boolean)} decided in {@code begin} before the hand pass.
     */
    public static boolean carriedArm(boolean right, boolean firstPerson) {
        if (firstPerson) return RigOwnCarryPose.carryingArm(right);
        return right ? carriedRight : carriedLeft;
    }

    /**
     * The bob vanilla added to each arm this frame, from the model's arm poses (SPYGLASS: none) and the frame's age, less the arm the blocking pose overwrote; read by
     * {@link #bob}. Same float math as vanilla ({@code AnimationUtils.bobModelPart}), so the difference with the recorded value is exact. Pure arithmetic, no allocation.
     */
    public static void computeBob(HumanoidModel<?> hm) {
        age = frameAge;
        boolean r = hm.rightArmPose != HumanoidModel.ArmPose.SPYGLASS && !goneRight, l = hm.leftArmPose != HumanoidModel.ArmPose.SPYGLASS && !goneLeft;
        BOB[0] = r ? RigOwnCarryPose.bobX(age, true) : 0F;
        BOB[1] = r ? RigOwnCarryPose.bobZ(age, true) : 0F;
        BOB[2] = l ? RigOwnCarryPose.bobX(age, false) : 0F;
        BOB[3] = l ? RigOwnCarryPose.bobZ(age, false) : 0F;
    }

    /** The bob (radians) vanilla left on the arm's xRot ({@code zRot} false) or zRot channel this frame. */
    public static float bob(boolean right, boolean zRot) {
        return BOB[(right ? 0 : 2) + (zRot ? 1 : 0)];
    }

    public static float age() {
        return age;
    }

    // ---- the dump ----

    /** The base pass of this frame starts (dump on): the weights and the yield it ran with. */
    public static void noteBase(double[] weight, double yieldRight, double yieldLeft) {
        System.arraycopy(weight, 0, BASE_W, 0, 6);
        YIELD[0] = yieldRight;
        YIELD[1] = yieldLeft;
        baseSeen = true;
    }

    /** One row the base applied (dump on): {@code joint.axis.side} and the delta after the limit, degrees. */
    public static void noteRow(String joint, String axis, String side, double delta) {
        if (ROWS.length() > 0) ROWS.append(", ");
        ROWS.append('"').append(joint).append('.').append(axis).append('.').append(side).append("\": ").append(Math.round(delta * 10000.0) / 10000.0);
    }

    /** The members the dump line gains for the local player: {@code base_w}, {@code base}, {@code bob}, {@code age}, {@code arm_yield}. */
    static void appendDump(StringBuilder b, HumanoidModel<?> hm) {
        if (!baseSeen) computeBob(hm); // an off run (no base pass): the bob vanilla added, for the comparison
        b.append(", \"base_w\": [");
        for (int g = 0; g < 6; g++) b.append(g > 0 ? ", " : "").append(baseSeen ? Math.round(BASE_W[g] * 10000.0) / 10000.0 : 0.0);
        b.append("], \"base\": {").append(baseSeen ? ROWS : "").append('}');
        b.append(", \"bob\": {\"right\": [").append(BOB[0]).append(", ").append(BOB[1]).append("], \"left\": [").append(BOB[2]).append(", ").append(BOB[3]).append("]}");
        b.append(", \"age\": ").append(age);
        b.append(", \"arm_yield\": {\"right\": ").append(baseSeen ? YIELD[0] : 0.0).append(", \"left\": ").append(baseSeen ? YIELD[1] : 0.0).append('}');
    }
}
