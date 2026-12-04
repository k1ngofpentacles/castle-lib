package dev.movingcastle.castlelib.rig.anim;

import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * lq-214 P2 item 6: the connected-limb check (USER decisions.md:735: in first person no limb of the player's own body may float
 * cut off on screen; every drawn arm runs on past a screen edge). Pure, loads on any side.
 *
 * <p>For each key of a clip's {@code first_person.hand} track the arm's root end (the shoulder end of the arm cube) is placed the
 * way vanilla places an empty hand and projected with the body pass's projection; a root (centre or a corner of the end face)
 * inside the view frustum at 16:9 or 21:9 is a finding.
 *
 * <p>Vanilla chain (NeoForge 21.1.265 sources), view space, blocks, camera at the origin looking along -z, no swing and no equip
 * offset: {@code ItemInHandRenderer.renderPlayerArm} :248-259 {@code translate(f*0.64, -0.6, -0.72), rotY(f*45), translate(f*-1, 3.6, 3.5),
 * rotZ(f*120), rotX(200), rotY(f*-135), translate(f*5.6, 0, 0)}; then {@code PlayerRenderer.renderRightHand/renderLeftHand}
 * :191-194 into {@code renderHand} :212 {@code ModelPart.render}, whose {@code translateAndRotate} moves to the arm part's pivot
 * ({@code (-5f, 2, 0)} px, {@code f} 1 right and -1 left; the part's xRot is zeroed at :210). The arm cube is 4 x 12 x 4 px with
 * its top (the shoulder end) at part y -2 and its centre at x {@code -f} px, so the root end face is {@code y = -2 px}, x {@code -f +- 2}, z {@code +-2}.
 * The key's matrix is applied before all of it (the draw hook's point, just after {@code renderArmWithItem}'s {@code pushPose}, :399).
 *
 * <p>The projection (lq-214 P2c) is the body pass's: vertical FOV {@link AnimBodyView.Config#widest()}, the body FOV for the largest
 * FOV option (110, the mapping is monotonic for share up to 1, so that is the widest the body is ever drawn), near plane 0.05
 * (GameRenderer :985). At the placeholder numbers that is vanilla's fixed 70 ({@code GameRenderer.renderItemInHand} :932,
 * {@code getFov} :862). Each finding names the FOV.
 *
 * <p><b>Mirror.</b> A key is authored for the right arm; on the left arm its x position and y and z rotations are negated
 * ({@link AnimHandMath#mirrorLeft}). The left arm of a mirrored key is the mirror image of the right arm of the key, and both
 * projections are symmetric in x, so a key is checked against the right arm only: one check covers both handednesses.
 *
 * <p>Cannot see: held items (vanilla draws no arm for them), other mods' own first-person drawing, the clip's arm-joint rows (they turn the
 * arm about the shoulder, which stays put), a swing or an equip dip, the segment between two keys.
 */
public final class AnimHandRootCheck {
    /** Vanilla's fixed hand-pass vertical field of view, degrees (the placeholder body FOV; {@code GameRenderer.getFov} :862). */
    public static final double HAND_FOV_DEG = 70.0;
    public static final double NEAR = AnimBodyView.NEAR;
    private static final double[] ASPECTS = {16.0 / 9.0, 21.0 / 9.0};
    private static final String[] ASPECT_NAMES = {"16:9", "21:9"};
    private static final String[] SIDE_NAMES = {"main", "off"};
    /** The arm cube runs from part y -2 px (shoulder end) to +10 px (hand end). */
    private static final double ARM_TOP_PX = -2.0, ARM_BOTTOM_PX = 10.0;
    /** Sample points along the arm axis for the own-limb figure (shoulder end to hand end, both included). */
    public static final int AXIS_SAMPLES = 25;

    private AnimHandRootCheck() {
    }

    private static Matrix4d keyMatrix(AnimHandTrack track, int key) {
        return new Matrix4d().translationRotate(
                track.pos(key, 0) / 16.0, track.pos(key, 1) / 16.0, track.pos(key, 2) / 16.0,
                track.quat(key, 0), track.quat(key, 1), track.quat(key, 2), track.quat(key, 3));
    }

    /** {@code m} times vanilla's empty-hand chain and the arm part's pivot: leaves {@code m} in the arm part's frame. */
    private static void armFrame(Matrix4d m, boolean right) {
        double f = right ? 1.0 : -1.0;
        m.translate(f * 0.64, -0.6, -0.72).rotateY(Math.toRadians(f * 45)).translate(f * -1.0, 3.6, 3.5)
                .rotateZ(Math.toRadians(f * 120)).rotateX(Math.toRadians(200)).rotateY(Math.toRadians(f * -135)).translate(f * 5.6, 0, 0)
                .translate(-5 * f / 16.0, 2 / 16.0, 0);
    }

    /** The root end of the arm's top face as view-space points for {@code right} (centre, then four corners), written into {@code out[5][3]}. */
    public static void rootPoints(AnimHandTrack track, int key, boolean right, double[][] out) {
        rootPoints(keyMatrix(track, key), right, out);
    }

    private static void rootPoints(Matrix4d m, boolean right, double[][] out) {
        double f = right ? 1.0 : -1.0;
        armFrame(m, right);
        double cx = -f / 16.0, cy = ARM_TOP_PX / 16.0;
        double[][] local = {{cx, cy, 0}, {cx - 2 / 16.0, cy, -2 / 16.0}, {cx + 2 / 16.0, cy, -2 / 16.0},
                {cx - 2 / 16.0, cy, 2 / 16.0}, {cx + 2 / 16.0, cy, 2 / 16.0}};
        Vector3d v = new Vector3d();
        for (int i = 0; i < 5; i++) {
            m.transformPosition(local[i][0], local[i][1], local[i][2], v);
            out[i][0] = v.x;
            out[i][1] = v.y;
            out[i][2] = v.z;
        }
    }

    /** Points along the drawn arm's axis, shoulder end to hand end, in view space, written into {@code out[n][3]} (any {@code n >= 2}). */
    public static void axisPoints(Matrix4d key, boolean right, double[][] out) {
        double f = right ? 1.0 : -1.0;
        Matrix4d m = new Matrix4d(key);
        armFrame(m, right);
        Vector3d v = new Vector3d();
        int n = out.length;
        for (int i = 0; i < n; i++) {
            double y = (ARM_TOP_PX + (ARM_BOTTOM_PX - ARM_TOP_PX) * i / (n - 1)) / 16.0;
            m.transformPosition(-f / 16.0, y, 0, v);
            out[i][0] = v.x;
            out[i][1] = v.y;
            out[i][2] = v.z;
        }
    }

    /** Normalised device x and y of a view-space point at vanilla's fixed 70 degrees (NaN when it is not in front of the near plane). */
    public static void ndc(double[] view, double aspect, double[] out) {
        AnimBodyView.ndc(view, HAND_FOV_DEG, aspect, out);
    }

    /** The findings of a clip's hand tracks (empty when it has none, or every arm root stays off screen at the widest body FOV). */
    public static List<String> findings(AnimClipDef.FirstPerson fp) {
        List<String> out = new ArrayList<>();
        if (fp == null) return out;
        AnimBodyView.Config cfg = AnimBodyView.config();
        double fov = cfg.widest();
        double[][] pts = new double[5][3];
        double[] n = new double[2];
        for (int side = 0; side < 2; side++) {
            AnimHandTrack tr = fp.hand(side);
            if (tr == null) continue;
            for (int k = 0; k < tr.size(); k++) {
                String hit = null;
                // the key is authored for the right arm; the left arm is its mirror image (class javadoc), so the right arm is checked
                rootPoints(tr, k, true, pts);
                for (int a = 0; a < ASPECTS.length && hit == null; a++) {
                    for (int p = 0; p < pts.length && hit == null; p++) {
                        AnimBodyView.ndc(pts[p], fov, ASPECTS[a], n);
                        if (Math.abs(n[0]) <= 1 && Math.abs(n[1]) <= 1) {
                            hit = String.format(Locale.ROOT, "first_person.hand key t=%s side %s: the arm's root is on screen (x %.2f, y %.2f in NDC, %s, body FOV %.1f at FOV option %d); the arm would float (USER decisions.md:735)",
                                    trim(tr.time(k)), SIDE_NAMES[side], n[0], n[1], ASPECT_NAMES[a], fov, (int) AnimBodyView.OPTION_MAX);
                        }
                    }
                }
                if (hit != null) out.add(hit);
            }
        }
        return out;
    }

    /**
     * The own-limb figure of the vanilla empty arm at rest (key = identity), percent, for a FOV option and an aspect (index 0 16:9, 1 21:9):
     * of the points along the arm that a human would see, the share on screen through the body FOV for that option
     * ({@link AnimBodyView#limbFigure}). NaN when none is in the human field.
     */
    public static double restFigure(AnimBodyView.Config cfg, double option, int aspect) {
        return figure(new Matrix4d(), cfg, option, aspect);
    }

    private static double figure(Matrix4d key, AnimBodyView.Config cfg, double option, int aspect) {
        double[][] pts = new double[AXIS_SAMPLES][3];
        axisPoints(key, true, pts);
        return AnimBodyView.limbFigure(pts, cfg.bodyFov(option), ASPECTS[aspect], cfg.human());
    }

    /**
     * The own-limb figure of a clip's first_person.hand keys, one line per key ("information, not a warning"): at the default FOV option
     * (70) and at 110, both aspects. Printed with the vanilla rest arm's line first. Empty when the clip has no hand track.
     */
    public static List<String> figures(AnimClipDef.FirstPerson fp) {
        List<String> out = new ArrayList<>();
        if (fp == null || (fp.hand(0) == null && fp.hand(1) == null)) return out;
        AnimBodyView.Config cfg = AnimBodyView.config();
        out.add("own-limb figure, vanilla rest arm: " + line(new Matrix4d(), cfg));
        for (int side = 0; side < 2; side++) {
            AnimHandTrack tr = fp.hand(side);
            if (tr == null) continue;
            for (int k = 0; k < tr.size(); k++) {
                out.add("own-limb figure, first_person.hand key t=" + trim(tr.time(k)) + " side " + SIDE_NAMES[side] + ": " + line(keyMatrix(tr, k), cfg));
            }
        }
        return out;
    }

    private static String line(Matrix4d key, AnimBodyView.Config cfg) {
        StringBuilder b = new StringBuilder();
        for (double option : new double[] {70.0, 110.0}) {
            for (int a = 0; a < ASPECTS.length; a++) {
                double v = figure(key, cfg, option, a);
                b.append(String.format(Locale.ROOT, "%sFOV %d %s %s", b.length() == 0 ? "" : ", ", (int) option, ASPECT_NAMES[a],
                        Double.isNaN(v) ? "n/a" : String.format(Locale.ROOT, "%.0f%%", v)));
            }
        }
        return b.toString();
    }

    private static String trim(double t) {
        return t == Math.rint(t) ? Long.toString((long) t) : Double.toString(t);
    }
}
