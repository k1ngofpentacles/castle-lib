package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.math.RigChain;
import net.minecraft.world.entity.LivingEntity;

/**
 * Twist chain A2 (spec {@code docs/design/castle-lib-twist-chain.md} 4.2 and 4.3): the look is kept through a trunk turn,
 * and the cast stance turn is gated. Pure apart from {@link #stanceGated}'s entity reads; render thread only (scratch arrays
 * are shared).
 *
 * <p>The head's world orientation after a trunk turn is {@code Ry(stance) x M x N}: the stance turn is the render stack's
 * {@code Ry(stance)}, {@code M} the waist follow ({@link RigWaistFollow#rotation}), {@code N} the head's own angles. To keep
 * the look {@code V} (vanilla's head angles) the head takes {@code N = M^T Ry(-stance) V}, held inside the neck's range. Where
 * the neck's rotation limit bites, the look wins and the trunk's turn is cut by the excess: the stance first, then the back
 * (the waist twist), counted in {@link #cuts()}.
 */
public final class RigLook {
    private static final double[] P = new double[9], O = new double[9], G2 = new double[9];
    private static final double[] V = new double[9], G = new double[9], M = new double[9], N = new double[9], RY = new double[9];
    private static final float[] EUL = new float[3];
    private static long cuts;

    private RigLook() {
    }

    /** Times a trunk turn was cut so that the look could win at the neck's limit. */
    public static long cuts() {
        return cuts;
    }

    /** Channel-space limits (radians): neck x (min, max), neck y (+-), neck z (min, max), waist twist (min, max). */
    public record Limits(RigJoints joints, float xLo, float xHi, float yLim, float zLo, float zHi, float twLo, float twHi) {
    }

    private static volatile Limits cache;

    public static Limits limits(RigJoints joints) {
        Limits l = cache;
        if (l != null && l.joints == joints) return l;
        float xLo = (float) Math.toRadians(-75), xHi = (float) Math.toRadians(60), y = (float) Math.toRadians(80);
        float zLo = (float) Math.toRadians(-45), zHi = (float) Math.toRadians(45), tLo = (float) Math.toRadians(-30), tHi = (float) Math.toRadians(30);
        RigJoints.Joint neck = joints == null ? null : joints.joint("neck");
        if (neck != null) {
            for (RigJoints.Axis a : neck.axes()) {
                float p = a.toChannel(RigJoints.CENTER, a.min()), q = a.toChannel(RigJoints.CENTER, a.max());
                switch (a.channel()) {
                    case X_ROT -> { xLo = Math.min(p, q); xHi = Math.max(p, q); }
                    case Y_ROT -> y = Math.max(Math.abs(p), Math.abs(q));
                    case Z_ROT -> { zLo = Math.min(p, q); zHi = Math.max(p, q); }
                    default -> { }
                }
            }
        }
        RigJoints.Joint waist = joints == null ? null : joints.joint("waist");
        if (waist != null) {
            for (RigJoints.Axis a : waist.axes()) {
                if (a.channel() != RigJoints.Channel.TWIST) continue;
                float p = a.toChannel(RigJoints.CENTER, a.min()), q = a.toChannel(RigJoints.CENTER, a.max());
                tLo = Math.min(p, q);
                tHi = Math.max(p, q);
            }
        }
        l = new Limits(joints, xLo, xHi, y, zLo, zHi, tLo, tHi);
        cache = l;
        return l;
    }

    /** True when a Castle Lib source wrote a trunk turn or bend this frame: a stance turn, or a waist hinge (null = none). Else the head stays vanilla's. */
    public static boolean trunkTurn(float stanceDeg, float[] waistHinges) {
        return stanceDeg != 0F || (waistHinges != null && (waistHinges[0] != 0F || waistHinges[1] != 0F || waistHinges[2] != 0F));
    }

    /** HumanoidModel's arm pivot x (px, magnitude) before the attack swing moves it (setupAttackAnimation :372-375). */
    public static final float ARM_PIVOT_X = 5F;

    /**
     * Takes back vanilla's attack swing turn (spec 4.3 tail): {@code s} = {body.yRot, rightArm.x, rightArm.z, leftArm.x,
     * leftArm.z}, set to the values before the swing (body 0, arms at -5 / +5 and z 0).
     */
    public static void undoSwing(float[] s) {
        s[0] = 0F;
        s[1] = -ARM_PIVOT_X;
        s[2] = 0F;
        s[3] = ARM_PIVOT_X;
        s[4] = 0F;
    }

    /** Spec 4.3: no stance turn while swimming, crawling, gliding, sleeping, riding, or blocking (executive, shield arm: the block arc follows the look). */
    public static boolean stanceGated(LivingEntity e) {
        return e.isSwimming() || e.isVisuallySwimming() || e.isFallFlying() || e.isSleeping() || e.isPassenger() || e.isBlocking();
    }

    /** While blocking there is no Castle Lib trunk turn at all: the stance turn is dropped and the waist twist is held at 0. */
    public static boolean noTrunkTurn(LivingEntity e) {
        return e.isBlocking();
    }

    /** The waist twist after the gate: 0 while {@code blocking} (the stance turn is dropped too), else {@link #gateTwist}. */
    public static float twistAfterGate(boolean blocking, double stanceDeg, float twist, float lo, float hi) {
        return blocking ? 0F : gateTwist(stanceDeg, twist, lo, hi);
    }

    /**
     * The back takes the hips' share of a gated stance turn: the new waist twist (radians) = {@code twist + stance}, held
     * inside {@code [lo, hi]}; the rest is cut.
     */
    public static float gateTwist(double stanceDeg, float twist, float lo, float hi) {
        return (float) Math.max(lo, Math.min(hi, twist + Math.toRadians(stanceDeg)));
    }

    /**
     * Solves the head's pre-follow angles for the look.
     *
     * @param fw       the waist follow, re-framed here for the (possibly cut) hinges; left framed for the final hinges
     * @param body     the body chain, or null (no waist hinge: M = identity)
     * @param hinges   the waist hinges {bendX, bendZ, twist, ...}; the twist (index 2) is cut in place
     * @param bp       the body part's {x, y, z, xRot, yRot, zRot} (vanilla's)
     * @param vanilla  the head's angles {x, y, z} as setupAnim left them (the look)
     * @param posed    the head's angles after the pose sources (the vanilla ones plus the pose's neck rows)
     * @param stance   {stance turn in degrees}, in and out (cut in place)
     * @param headOut  the head's angles {x, y, z} to write before the follow
     * @return true when the trunk's turn was cut
     */
    public static boolean solve(RigWaistFollow fw, RigChain body, float[] hinges, float[] bp, float[] vanilla, float[] posed,
                                Limits n, double[] stance, float[] headOut) {
        return solve(fw, body, hinges, bp, vanilla, posed, n, stance, headOut, null, null, n.yLim, false);
    }

    /**
     * PROVISIONAL(body-turns-before-neck-limit) (USER card 2026-12-11, "Head always follows the look"): the neck turn, against the chest, that the drawn
     * body follows the look at: past it the body turns on (the stance) until the neck needs no more than this, so the neck never meets its range (80).
     * Vanilla's own body follow starts at 50 against the HEAD (LivingEntity.tickHeadTurn); this is against the chest, which a clip may have turned.
     */
    public static final double NECK_FOLLOW_DEG = 70.0;

    /** The last solve's wanted head orientation {@code V O D} (row-major, the body's frame): what the drawn head's world orientation should be. The probe's target. */
    public static final double[] LAST_WANT = new double[9];

    /**
     * PROVISIONAL(head-follows-look) (USER card 2026-12-11, "Head always follows the look"): {@link #solve(RigWaistFollow, RigChain, float[], float[],
     * float[], float[], Limits, double[], float[])} with the rule's whole chain. The head's world orientation is the look {@code V}, then the pose's own
     * head angles, then {@code offset} (a clip's neck rows as an offset about the look, row-major, null = none); what the root's rotation does to the head
     * ({@code rootRot}, row-major, null = none) is taken out with the waist's and the stance's. {@code follow}: the neck turn (radians) the body follows the look at;
     * past it, when {@code lever}, the stance turn takes the excess (the caller turns the drawn body by the stance), after the stance's own cut and the back's.
     */
    public static boolean solve(RigWaistFollow fw, RigChain body, float[] hinges, float[] bp, float[] vanilla, float[] posed,
                                Limits n, double[] stance, float[] headOut, double[] rootRot, double[] offset, double follow, boolean lever) {
        RigWaistFollow.toMatrix(vanilla[0], vanilla[1], vanilla[2], V);
        // the pose's own neck rows: an offset O = V^T P in the head's local frame, laid on top of the look
        RigWaistFollow.toMatrix(posed[0], posed[1], posed[2], P);
        for (int r = 0; r < 3; r++) {
            for (int k = 0; k < 3; k++) O[r * 3 + k] = V[r] * P[k] + V[3 + r] * P[3 + k] + V[6 + r] * P[6 + k];
        }
        if (offset != null) { // the clips' neck rows, about the look: O = O D
            mul(O, offset, G2);
            System.arraycopy(G2, 0, O, 0, 9);
        }
        mul(V, O, LAST_WANT);
        boolean cut = false;
        for (int it = 0; ; it++) {
            fw.frame(body, hinges, bp[0], bp[1], bp[2], bp[3], bp[4], bp[5]);
            fw.rotation(M);
            double s = -Math.toRadians(stance[0]), c = Math.cos(s), sn = Math.sin(s);
            RY[0] = c; RY[1] = 0; RY[2] = sn; RY[3] = 0; RY[4] = 1; RY[5] = 0; RY[6] = -sn; RY[7] = 0; RY[8] = c;
            mul(RY, V, G);
            mul(G, O, G2); // look, then the pose's offset
            if (rootRot != null) { // the root turns the whole figure after the stance: G2 = R^T G2
                for (int r = 0; r < 3; r++) {
                    for (int k = 0; k < 3; k++) G[r * 3 + k] = rootRot[r] * G2[k] + rootRot[3 + r] * G2[3 + k] + rootRot[6 + r] * G2[6 + k];
                }
                System.arraycopy(G, 0, G2, 0, 9);
            }
            for (int r = 0; r < 3; r++) { // N = M^T G2
                for (int k = 0; k < 3; k++) N[r * 3 + k] = M[r] * G2[k] + M[3 + r] * G2[3 + k] + M[6 + r] * G2[6 + k];
            }
            RigWaistFollow.toEuler(N, vanilla[0], vanilla[1], vanilla[2], EUL);
            double excess = Math.abs(EUL[1]) - follow;
            if (excess <= 1.0E-4) break;
            if (it >= 6) break; // the neck stops at its limit below
            double dir = Math.signum(EUL[1]);
            double remain = excess;
            boolean did = false;
            double sr = Math.toRadians(stance[0]);
            if (sr * dir < 0) { // the stance turn adds to the neck turn: cut it first
                double take = Math.min(Math.abs(sr), remain);
                sr += dir * take;
                remain -= take;
                stance[0] = Math.toDegrees(sr);
                did = true;
            }
            if (remain > 1.0E-4 && hinges != null && hinges[2] * dir < 0) { // then the back's
                double take = Math.min(Math.abs(hinges[2]), remain);
                hinges[2] += (float) (dir * take);
                remain -= take;
                did = true;
            }
            if (did) cut = true;
            if (remain > 1.0E-4 && lever) { // then the drawn body follows the look: the stance turn takes what is left (not a cut: the trunk's own turn was kept)
                sr = Math.toRadians(stance[0]) + dir * remain;
                stance[0] = Math.toDegrees(sr);
                did = true;
            }
            if (!did) break; // nothing of the trunk's turn adds to it
        }
        headOut[0] = Math.max(Math.min(n.xLo, vanilla[0]), Math.min(Math.max(n.xHi, vanilla[0]), EUL[0]));
        headOut[1] = Math.max(-n.yLim, Math.min(n.yLim, EUL[1]));
        headOut[2] = Math.max(Math.min(n.zLo, vanilla[2]), Math.min(Math.max(n.zHi, vanilla[2]), EUL[2]));
        if (cut) cuts++;
        return cut;
    }

    private static void mul(double[] a, double[] b, double[] c) {
        for (int r = 0; r < 3; r++) {
            for (int k = 0; k < 3; k++) c[r * 3 + k] = a[r * 3] * b[k] + a[r * 3 + 1] * b[3 + k] + a[r * 3 + 2] * b[6 + k];
        }
    }
}
