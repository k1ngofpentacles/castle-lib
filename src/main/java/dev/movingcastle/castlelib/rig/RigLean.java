package dev.movingcastle.castlelib.rig;

import dev.movingcastle.castlelib.rig.anim.CanonClip;

import java.util.List;

/**
 * Canon T4 part A, PROVISIONAL(anatomical-lean) (USER docs/showcase/decisions.md:1011-1013): the look-down lean as data. The neck stops at 60 down;
 * past it the body leans, 0 to 30 degrees over 60 to 90 down, with the legs, hips, spine split, knee and root shift of the Blender export
 * {@code canon/lean_standing.json} (T6 round 3, derived from CMU Graphics Lab Motion Capture Database subject 115: mocap.cs.cmu.edu). The clip is
 * keyed by look pitch (tick = pitch down, degrees) and sampled linearly between its keys, held outside them; nothing of it is retyped here.
 *
 * <p>Pure and common (no Minecraft class), no state, no allocation: a function of the look pitch only, so the pose (third person and own body),
 * the camera, the reach and the projectiles read the same numbers. {@link #carry} is the one place the posed back and root move a point of the
 * upright figure; the eye and the tests use it, and the lean and the sneak layers feed it their rows.
 *
 * <p>Frame of {@link #carry}: model px, x to the right, y up, z forward, origin the neck pivot of the upright figure (as {@link RigEye}); the hip
 * line is {@link #HIP_BELOW_NECK_PX} below it.
 */
public final class RigLean {
    public static final String CLIP = "lean_standing";
    /** The look pitch the lean starts at: the neck's stop (USER :920). Below it no row is written and nothing differs from 0.9.3.1. */
    public static final float START_DEG = 60F;
    /** The hip line below the neck pivot (the root turns about it), model px. */
    public static final float HIP_BELOW_NECK_PX = 12F;

    private static final class Table {
        final CanonClip clip;
        final String name;
        final int rootY, rootZ, rootPitch, waist, neck, shoulderR, hipR, hipL, kneeR, kneeL, ankleR, ankleL;
        final float[] hinge, share, shareZ, shareTwist, leanShare;
        final double signFlex, signLateral, signRotation;

        Table(String name) {
            this.name = name;
            clip = CanonClip.bundled(name);
            rootY = need("root", "shift_y", "center");
            rootZ = need("root", "shift_z", "center");
            rootPitch = need("root", "pitch", "center");
            waist = need("waist", "flexion", "center");
            neck = need("neck", "flexion", "center");
            shoulderR = need("shoulder", "flexion", "right");
            hipR = need("hip", "flexion", "right");
            hipL = need("hip", "flexion", "left");
            kneeR = need("knee", "flexion", "right");
            kneeL = need("knee", "flexion", "left");
            ankleR = need("ankle", "dorsiflexion", "right");
            ankleL = need("ankle", "dorsiflexion", "left");
            RigJoints.Spread sp = clip.joints().joint("waist").spread();
            List<Float> at = sp.hinges(), bx = sp.bendX();
            hinge = new float[at.size()];
            share = new float[at.size()];
            shareZ = new float[at.size()];
            shareTwist = new float[at.size()];
            for (int i = 0; i < hinge.length; i++) {
                hinge[i] = at.get(i);
                share[i] = bx.get(i);
                shareZ[i] = sp.bendZ().get(i);
                shareTwist[i] = sp.twist().get(i);
            }
            RigJoints.Joint w = clip.joints().joint("waist");
            signFlex = w.axis("flexion").sign();
            signLateral = w.axis("lateral_flexion_right").sign();
            signRotation = w.axis("rotation_right").sign();
            leanShare = readLeanShare(name, hinge.length);
        }

        /** The clip's own spine split: canon.parameters.waist_spread_bend_x of the shipped file (the Blender export of the lean was solved with it). */
        private static float[] readLeanShare(String name, int n) {
            try (java.io.InputStream in = RigLean.class.getResourceAsStream(CanonClip.DIR + name + ".json")) {
                if (in == null) throw new IllegalStateException(name + " is missing from the jar");
                var o = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                var a = o.getAsJsonObject("canon").getAsJsonObject("parameters").getAsJsonArray("waist_spread_bend_x");
                if (a.size() != n) throw new IllegalStateException(name + " waist_spread_bend_x has " + a.size() + " shares, the back has " + n + " hinges");
                float[] s = new float[n];
                for (int i = 0; i < n; i++) s[i] = a.get(i).getAsFloat();
                return s;
            } catch (java.io.IOException e) {
                throw new IllegalStateException("cannot read " + name, e);
            }
        }

        private int need(String joint, String axis, String side) {
            int c = clip.channel(joint, axis, side);
            if (c < 0) throw new IllegalStateException(name + " has no row " + joint + "." + axis + "." + side);
            return c;
        }
    }

    /** The posed back of joints.json (waist hinges and shares, axis signs): all {@link #carry} needs. Independent of the lean clip. */
    private static final class Back {
        final float[] hinge, share, shareZ, shareTwist;
        final double signFlex, signLateral, signRotation;

        Back() {
            RigJoints.Joint w = RigJoints.loadBundled().joint("waist");
            RigJoints.Spread sp = w.spread();
            List<Float> at = sp.hinges(), bx = sp.bendX();
            hinge = new float[at.size()];
            share = new float[at.size()];
            shareZ = new float[at.size()];
            shareTwist = new float[at.size()];
            for (int i = 0; i < hinge.length; i++) {
                hinge[i] = at.get(i);
                share[i] = bx.get(i);
                shareZ[i] = sp.bendZ().get(i);
                shareTwist[i] = sp.twist().get(i);
            }
            signFlex = w.axis("flexion").sign();
            signLateral = w.axis("lateral_flexion_right").sign();
            signRotation = w.axis("rotation_right").sign();
        }
    }

    private static volatile Back back;

    private static Back back() {
        Back b = back;
        if (b == null) {
            b = new Back();
            back = b;
        }
        return b;
    }

    private static volatile Table table;
    private static volatile boolean failed;

    private RigLean() {
    }

    /**
     * The lean's table, or null when the canon clip is missing or broken (one WARN, remembered, never retried). Every public sampler returns the
     * neutral then (0 rows, no lean), and {@link RigEye#leanScale} is 0, so nothing leans and the neck is not stopped.
     */
    private static Table t() {
        Table x = table;
        if (x == null && !failed) {
            synchronized (RigLean.class) {
                x = table;
                if (x == null && !failed) {
                    x = tryTable(CLIP);
                    if (x == null) failed = true;
                    else table = x;
                }
            }
        }
        return x;
    }

    private static Table tryTable(String name) {
        try {
            return new Table(name);
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger("castlelib").warn("[castlelib] lean clip '{}' is unusable ({}); the look-down lean stays off", name, e.getMessage());
            return null;
        }
    }

    /** True when the lean clip loaded: when false there is no lean (and the neck is not stopped at 60). */
    public static boolean available() {
        return t() != null;
    }

    /** Test seam: true when a lean table can be built from the canon clip {@code name} (one WARN when not); does not touch the cached table. */
    public static boolean canLoad(String name) {
        return tryTable(name) != null;
    }

    /** The clip (for the pose writer and tests), or null when it is not available. */
    public static CanonClip clip() {
        Table x = t();
        return x == null ? null : x.clip;
    }

    /** True when clip channel {@code c} is the root's pitch / the waist's flexion / the neck's flexion row. */
    public static boolean isRootPitch(int c) {
        Table x = t();
        return x != null && c == x.rootPitch;
    }

    public static boolean isWaistFlexion(int c) {
        Table x = t();
        return x != null && c == x.waist;
    }

    public static boolean isNeckFlexion(int c) {
        Table x = t();
        return x != null && c == x.neck;
    }

    /** The tick of a look: the clip's tick is the look pitch down in degrees, held at its ends. */
    private static double tick(float lookDeg) {
        return lookDeg;
    }

    public static float rootPitch(float lookDeg) {
        Table x = t();
        if (x == null) return 0F;
        return x.clip.value(x.rootPitch, tick(lookDeg));
    }

    public static float waistFlexion(float lookDeg) {
        Table x = t();
        if (x == null) return 0F;
        return x.clip.value(x.waist, tick(lookDeg));
    }

    /** The neck's flexion row: the look itself up to 60, 60 past it. */
    public static float neck(float lookDeg) {
        Table x = t();
        if (x == null) return 0F;
        return x.clip.value(x.neck, tick(lookDeg));
    }

    public static float rootShiftY(float lookDeg) {
        Table x = t();
        if (x == null) return 0F;
        return x.clip.value(x.rootY, tick(lookDeg));
    }

    public static float rootShiftZ(float lookDeg) {
        Table x = t();
        if (x == null) return 0F;
        return x.clip.value(x.rootZ, tick(lookDeg));
    }

    public static float hip(float lookDeg) {
        Table x = t();
        if (x == null) return 0F;
        return x.clip.value(x.hipR, tick(lookDeg));
    }

    public static float knee(float lookDeg) {
        Table x = t();
        if (x == null) return 0F;
        return x.clip.value(x.kneeR, tick(lookDeg));
    }

    public static float ankle(float lookDeg) {
        Table x = t();
        if (x == null) return 0F;
        return x.clip.value(x.ankleR, tick(lookDeg));
    }

    public static float shoulder(float lookDeg) {
        Table x = t();
        if (x == null) return 0F;
        return x.clip.value(x.shoulderR, tick(lookDeg));
    }

    /**
     * The chest's total forward turn at a look, degrees: the root's pitch plus the whole waist flexion (0 up to 60 down, 30 at 90). What the arms
     * keep their world angle against, and what the own body's offset turns with.
     */
    public static float chestTurn(float lookDeg) {
        return rootPitch(lookDeg) + waistFlexion(lookDeg);
    }

    /**
     * Carries {@code p} (the upright figure's point above the hips, see the class frame) through a posed back and root, in place: the waist's whole
     * flexion {@code waistDeg} spread over its three hinges (highest first, each turning everything above it, the shares of
     * {@code joints.json} waist.spread.bend_x), the root's pitch {@code rootPitchDeg} about the hip line, then the root's shifts ({@code shiftYPx} up,
     * {@code shiftZPx} forward). The same function the posed rig's neck pivot moves by: it reproduces {@code RigFigureMath.points}.
     */
    public static void carry(float[] p, float rootPitchDeg, float waistDeg, float shiftYPx, float shiftZPx) {
        carry(p, waistDeg, 0F, 0F, rootPitchDeg, 0F, 0F, 0F, shiftYPx, shiftZPx);
    }

    /**
     * {@link #carry(float[], float, float, float, float)} with all of the back and the root, as the figure builds them ({@code RigFigureMath}: the
     * waist's flexion, lateral flexion to the right and rotation to the right, each spread over the three hinges by its own shares, each hinge a bend
     * about the axis {@code (bend_x, bend_z)} and a twist; then the root: roll about z, pitch about x, yaw about y, all about the hip line, then the
     * shifts {@code sx} to the right, {@code sy} up, {@code sz} forward). Degrees and px. The sneak walk's root sways and its back bends sideways, so
     * the eye of the sneaking body needs all of it.
     */
    public static void carry(float[] p, float flexDeg, float lateralRightDeg, float rotationRightDeg, float pitchDeg, float yawDeg, float rollDeg, float sx, float sy, float sz) {
        carry(p, flexDeg, lateralRightDeg, rotationRightDeg, pitchDeg, yawDeg, rollDeg, sx, sy, sz, null);
    }

    /** The lean clip's own spine split (waist.spread.bend_x of its Blender source): the table's 5:4:3 stays the default of every other pose. */
    public static float[] bendShares() {
        Table x = t();
        return x == null ? null : x.leanShare;
    }

    /** {@link #carry} with the back's bend_x shares {@code shareX} (null: the table's, 5:4:3). */
    public static void carry(float[] p, float flexDeg, float lateralRightDeg, float rotationRightDeg, float pitchDeg, float yawDeg, float rollDeg, float sx, float sy, float sz, float[] shareX) {
        Back x = back(); // the back's hinges come from joints.json, not from the lean clip: the sneak eye carries through them with no lean clip too
        float[] share = shareX != null && shareX.length == x.share.length ? shareX : x.share;
        double X = -p[0], Y = -p[1], Z = -p[2]; // the figure's frame: x to the left, y down, z back
        for (int i = x.hinge.length - 1; i >= 0; i--) {
            double bx = Math.toRadians(flexDeg) * x.signFlex * share[i], bz = Math.toRadians(lateralRightDeg) * x.signLateral * x.shareZ[i];
            double tw = Math.toRadians(rotationRightDeg) * x.signRotation * x.shareTwist[i], hy = x.hinge[i];
            double bend = Math.hypot(bx, bz);
            double ux = bend > 0 ? bx / bend : 1.0, uz = bend > 0 ? bz / bend : 0.0;
            double cb = Math.cos(bend), sb = Math.sin(bend), k = 1.0 - cb, ct = Math.cos(tw), st = Math.sin(tw);
            double y0 = Y - hy, xa = ct * X + st * Z, za = -st * X + ct * Z; // twist about y first, then the bend, about the hinge line
            X = (cb + k * ux * ux) * xa - sb * uz * y0 + k * ux * uz * za;
            double ny = sb * uz * xa + cb * y0 - sb * ux * za + hy;
            Z = k * ux * uz * xa + sb * ux * y0 + (cb + k * uz * uz) * za;
            Y = ny;
        }
        double yy = Y - HIP_BELOW_NECK_PX;
        double a = Math.toRadians(-rollDeg), c = Math.cos(a), s = Math.sin(a);
        double x1 = c * X - s * yy, y1 = s * X + c * yy;
        a = Math.toRadians(pitchDeg);
        c = Math.cos(a);
        s = Math.sin(a);
        double y2 = c * y1 - s * Z, z2 = s * y1 + c * Z;
        a = Math.toRadians(yawDeg);
        c = Math.cos(a);
        s = Math.sin(a);
        double x3 = c * x1 + s * z2, z3 = -s * x1 + c * z2;
        p[0] = (float) -x3 + sx;
        p[1] = (float) -(y2 + HIP_BELOW_NECK_PX) + sy;
        p[2] = (float) -z3 + sz;
    }

    /** {@link #carry} with the lean's rows at a look, each scaled by {@code scale} (1 standing; the crouched amount, a constant, while crouching). */
    public static void carryLean(float[] p, float lookDeg, float scale) {
        Table x = t();
        if (x == null) return;
        carry(p, waistFlexion(lookDeg) * scale, 0F, 0F, rootPitch(lookDeg) * scale, 0F, 0F, 0F, rootShiftY(lookDeg) * scale, rootShiftZ(lookDeg) * scale, x.leanShare);
    }
}
