package dev.movingcastle.castlelib.rig.math;

import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.RigShoulderGlide;

import java.util.List;
import java.util.Map;

/**
 * The whole figure's lowest point (lq-376, lift to floor only): for a set of joint values and a root (pitch, roll and yaw about
 * the feet or the hip, then a lift) the lowest model-space y of the head, trunk, both arms (shoulder, elbow, wrist) and both legs
 * (hip, knee, ankle). Pure (no Minecraft classes), offline only: the clip lint ({@code AnimLint}) runs it, never the render path
 * (it allocates).
 *
 * <p><b>Mirror.</b> Part by part the same boxes and frames as {@code tools/rig/pose_sketch.py boxes_of(rig, parsed, 0.0,
 * smooth=False, taper=False, ankle="pose")}, and {@code tools/rig/lift_lint.py} calls that function: the back (spread over its
 * hinges, then the chest), the head with its hair and eyes, the arm (clavicle pivot, shoulder angles, the roll, elbow, the
 * capped forearm twist, wrist, seams), the leg (hip angles, the roll, knee, the pose's own ankle). Flat cubes: the drawn limbs
 * are narrowed inside them and the bend zones lie inside their hinges' boxes, so the true lowest point is never lower than this
 * one by more than the narrowing (a sole is 0.15 of a side narrower); the lint errs toward calling a lift too high only by that.
 * The fixture {@code tools/rig/fixtures/lift/lift.json} holds the Python figure's numbers; a GameTest holds this one to them.
 *
 * <p><b>Frame.</b> Model space, px, y DOWN; the soles stand at {@link #GROUND_Y_PX}. The root is {@code RigRootMath}'s: yaw, pitch
 * and roll (Ry * Rx * Rz(-roll)) about the pivot (hip y 12 or feet y 24), then the lift straight up (y minus lift px).
 */
public final class RigFigureMath {
    /** Model y of the soles (the neck is y 0). */
    public static final double GROUND_Y_PX = 24.0;
    private static final double LEG_X_PX = 1.9;

    private RigFigureMath() {
    }

    /** The key a row goes under: {@code joint.axis.side}, side one of right, left, center (an anatomical value in degrees, or px). */
    public static String key(String joint, String axis, String side) {
        return joint + "." + axis + "." + side;
    }

    /**
     * The lowest model-space y (px, y down; larger = lower) of the figure.
     *
     * @param rows    {@code joint.axis.side} to the anatomical value (degrees; px for shift axes); sides right, left or center only
     * @param hip     the root turns about the hip (y 12), else the feet (y 24)
     * @param liftPx  the root lift in px, up positive (not clamped here)
     */
    public static double lowest(RigJoints joints, Map<String, Double> rows, boolean hip, double yawDeg, double pitchDeg, double rollDeg,
                                double liftPx) {
        return lowest(joints, rows, hip, yawDeg, pitchDeg, rollDeg, liftPx, Part.ALL);
    }

    /** Which boxes {@link #lowest(RigJoints, Map, boolean, double, double, double, double, Part)} looks at. */
    public enum Part {
        /** Every box (the figure). */
        ALL,
        /** The head cube alone ({@code -4,-8,-4 .. 4,0,4} in the head frame: the face box, not its hair or eyes). */
        HEAD,
        /** The two foot boxes (the soles). */
        FEET
    }

    /** {@link #lowest(RigJoints, Map, boolean, double, double, double, double)} over the boxes of {@code part} only (DECIDED(roll-root-carries-ground, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)) tests: the head box and the soles). */
    public static double lowest(RigJoints joints, Map<String, Double> rows, boolean hip, double yawDeg, double pitchDeg, double rollDeg,
                                double liftPx, Part part) {
        return lowest(joints, rows, hip, yawDeg, pitchDeg, rollDeg, liftPx, part, Draw.GROUND);
    }

    /**
     * PROVISIONAL(roll-ground-parity) (castle-lib 0.9.7.0, tests): how the figure is built. {@link #GROUND} is what the ground math sees (foot box -2.05..2.05, the wide arm); the
     * DRAWN sets are what the game draws: the leg cube's foot (-2..2), and for {@link #DRAWN_SLIM} both slim arms (right cube -2..1, left -1..2; the hand box is the plain cube: the
     * game's 0.5 px slim shift belongs to the held item's frame only, see {@link #slimItemShiftPx}).
     */
    public record Draw(boolean drawnFoot, boolean slim) {
        public static final Draw GROUND = new Draw(false, false);
        public static final Draw DRAWN_WIDE = new Draw(true, false);
        public static final Draw DRAWN_SLIM = new Draw(true, true);
    }

    /** {@link #lowest(RigJoints, Map, boolean, double, double, double, double, Part)} on the figure as {@code draw} builds it. */
    public static double lowest(RigJoints joints, Map<String, Double> rows, boolean hip, double yawDeg, double pitchDeg, double rollDeg,
                                double liftPx, Part part, Draw draw) {
        Chan ch = new Chan(joints, rows);
        double py = hip ? RigRootMath.HIP_Y_PX : RigRootMath.FEET_Y_PX;
        double[] rootM = chain(trans(0, -liftPx, 0), trans(0, py, 0), rotY(Math.toRadians(yawDeg)), rotX(Math.toRadians(pitchDeg)),
                rotZ(Math.toRadians(-rollDeg)), trans(0, -py, 0));
        double[] best = {Double.NEGATIVE_INFINITY};
        double fg = draw.drawnFoot() ? 2.0 : 2.05;
        Sink sink = (m, lo, hi) -> {
            if (part == Part.HEAD && !(lo[0] == -4 && lo[1] == -8 && lo[2] == -4 && hi[1] == 0)) return;
            // a foot box: the sole at y 12, the drawn foot -2..2 or the ground math's -2.05..2.05 (the slim right arm's cube is also -2.., but ends at y 10)
            if (part == Part.FEET && !(lo[0] == -fg && hi[0] == fg && hi[1] == 12.0)) return;
            double[] t = mul(rootM, m);
            for (int xi = 0; xi < 2; xi++) {
                for (int yi = 0; yi < 2; yi++) {
                    for (int zi = 0; zi < 2; zi++) {
                        double x = xi == 0 ? lo[0] : hi[0], y = yi == 0 ? lo[1] : hi[1], z = zi == 0 ? lo[2] : hi[2];
                        double qy = t[4] * x + t[5] * y + t[6] * z + t[7];
                        if (qy > best[0]) best[0] = qy;
                    }
                }
            }
        };
        figure(joints, ch, sink, null, draw);
        if (part != Part.ALL && best[0] == Double.NEGATIVE_INFINITY) throw new IllegalStateException("RigFigureMath.lowest: no box matched part " + part + " (draw " + draw + ")");
        return best[0];
    }

    /**
     * The held item's slim shift in the hand's own frame (px), for {@code side} (right or left): the game's item frame is {@code hand x grip x T(g)}
     * ({@code RigHandFrame.composeSegment} conjugates the hand frame by the slim shift; {@code PlayerModel.translateToHand} moves the part's pivot by +0.5 right,
     * -0.5 left in the parent frame, so in the part frame the shift is {@code R^-1 (+-0.5, 0, 0)}, {@code R} the part's own angles with the roll written into them
     * ({@code RigRoll}: {@code Rz Ry Rx Ry(roll)})). Apply it only to the item carrier; the drawn hand box has no shift.
     */
    public static double[] slimItemShiftPx(RigJoints joints, Map<String, Double> rows, String side) {
        Chan c = new Chan(joints, rows);
        // the game's part angles carry the back's upper-half rotation (RigPose.followWaist), so R is the whole arm frame's rotation: upper x part x rotY(roll),
        // which is the figure's own arm frame; take it from the walk (the arm boxes are the only ones with lo y -2 and a non-trunk x)
        int want = RigJoints.RIGHT.equals(side) ? 0 : 1;
        double[][] got = {null, null};
        int[] n = {0};
        Sink sink = (m, lo, hi) -> {
            if (lo[1] == -2 && lo[0] != -4 && n[0] < 2) got[n[0]++] = m.clone();
        };
        figure(joints, c, sink, null, Draw.GROUND);
        double[] r = got[want];
        if (r == null) throw new IllegalStateException("RigFigureMath.slimItemShiftPx: no arm frame for " + side);
        double s = RigJoints.RIGHT.equals(side) ? 0.5 : -0.5;
        return new double[] {s * r[0], s * r[1], s * r[2]}; // R^-1 e_x is R's first row
    }

    /**
     * Every box of the figure in the figure's walk order, root and lift applied (castle-lib 0.9.7.0, the armed roll's figure test): each entry is 18 numbers, the box's
     * row-major 3x4 matrix (12: x row 0..3, y row 4..7, z row 8..11, model space px, y down) then its {@code lo} (3) and {@code hi} (3) in the box's own frame.
     * The walk order ends with the right side's six boxes (upper arm, forearm, hand, thigh, shin, foot) then the left side's six; the head cube is the box
     * {@code (-4,-8,-4)..(4,0,4)}.
     */
    public static List<double[]> boxes(RigJoints joints, Map<String, Double> rows, boolean hip, double yawDeg, double pitchDeg, double rollDeg, double liftPx) {
        return boxes(joints, rows, hip, yawDeg, pitchDeg, rollDeg, liftPx, Draw.GROUND);
    }

    /** {@link #boxes(RigJoints, Map, boolean, double, double, double, double)} on the figure as {@code draw} builds it. */
    public static List<double[]> boxes(RigJoints joints, Map<String, Double> rows, boolean hip, double yawDeg, double pitchDeg, double rollDeg, double liftPx, Draw draw) {
        Chan ch = new Chan(joints, rows);
        double py = hip ? RigRootMath.HIP_Y_PX : RigRootMath.FEET_Y_PX;
        double[] rootM = chain(trans(0, -liftPx, 0), trans(0, py, 0), rotY(Math.toRadians(yawDeg)), rotX(Math.toRadians(pitchDeg)),
                rotZ(Math.toRadians(-rollDeg)), trans(0, -py, 0));
        List<double[]> out = new java.util.ArrayList<>();
        Sink sink = (m, lo, hi) -> {
            double[] t = mul(rootM, m);
            double[] b = new double[18];
            System.arraycopy(t, 0, b, 0, 12);
            System.arraycopy(lo, 0, b, 12, 3);
            System.arraycopy(hi, 0, b, 15, 3);
            out.add(b);
        };
        figure(joints, ch, sink, null, draw);
        return out;
    }

    /**
     * Canon T4 part B fix round: the figure's joint points for a set of joint values and a root, model space, px, y down, z back (front is -z), after
     * the root and its lift. Keys: {@code neck} (the head pivot, top of the trunk), {@code head} (the head cube's centre), {@code hip}, {@code knee},
     * {@code ankle}, {@code sole} (the right leg's, bottom of the foot box below the ankle), and the frame of the trunk's top as four points
     * {@code chest_o}, {@code chest_x}, {@code chest_y}, {@code chest_z} (the origin and one px along each axis). A test compares these for the clip's rows and for the values
     * a layer wrote into the pose channels (read back as rows).
     */
    public static Map<String, double[]> points(RigJoints joints, Map<String, Double> rows, boolean hip) {
        return points(joints, rows, hip, null);
    }

    /** {@link #points(RigJoints, Map, boolean)} with the back's bend_x shares {@code bendX} instead of the table's (null: the table's). */
    public static Map<String, double[]> points(RigJoints joints, Map<String, Double> rows, boolean hip, float[] bendX) {
        Chan ch = new Chan(joints, rows);
        double py = hip ? RigRootMath.HIP_Y_PX : RigRootMath.FEET_Y_PX;
        // the root as RigRootMath.matrix builds it: shifts outermost (x and z toward the body's right / forward, y up), then the turn about the pivot
        double[] rootM = chain(trans(-rows.getOrDefault("root.shift_x.center", 0.0), -rows.getOrDefault("root.shift_y.center", 0.0),
                        -rows.getOrDefault("root.shift_z.center", 0.0)), trans(0, py, 0), rotY(Math.toRadians(rows.getOrDefault("root.yaw.center", 0.0))),
                rotX(Math.toRadians(rows.getOrDefault("root.pitch.center", 0.0))), rotZ(Math.toRadians(-rows.getOrDefault("root.roll.center", 0.0))),
                trans(0, -py, 0));
        Map<String, double[]> out = new java.util.LinkedHashMap<>();
        double knee = joints.joint("knee").hingePx(), ankle = joints.joint("ankle").hingePx();
        Sink sink = (m, lo, hi) -> {
            double[] t = mul(rootM, m);
            if (lo[0] == -4 && lo[1] == 0 && lo[2] == -2) { // the top of the trunk: its frame (origin and the three axes, as points one px along each)
                out.put("chest_o", pt(t, 0, 0, 0));
                out.put("chest_x", pt(t, 1, 0, 0));
                out.put("chest_y", pt(t, 0, 1, 0));
                out.put("chest_z", pt(t, 0, 0, 1));
            } else if (lo[0] == -4 && lo[1] == -8 && lo[2] == -4) { // the head cube
                out.put("neck", pt(t, 0, 0, 0));
                out.put("head", pt(t, 0, -4, 0));
            } else if (lo[0] == -2 && lo[1] == 0 && lo[2] == -2 && !out.containsKey("hip")) { // the right thigh: the leg frame
                out.put("hip", pt(t, 0, 0, 0));
                out.put("knee", pt(t, 0, knee, 0));
            } else if (lo[0] == -2 && lo[1] == knee && lo[2] == -2 && !out.containsKey("ankle")) { // the right shin
                out.put("ankle", pt(t, 0, ankle, 0));
            } else if (lo[0] == -2.05 && lo[1] == ankle && !out.containsKey("sole")) { // the right foot
                out.put("sole", pt(t, 0, 12, 0));
            }
        };
        figure(joints, ch, sink, bendX, Draw.GROUND);
        return out;
    }

    private static double[] pt(double[] m, double x, double y, double z) {
        return new double[] {m[0] * x + m[1] * y + m[2] * z + m[3], m[4] * x + m[5] * y + m[6] * z + m[7], m[8] * x + m[9] * y + m[10] * z + m[11]};
    }

    private interface Sink {
        void box(double[] m, double[] lo, double[] hi);
    }

    // ---- the channel values of a row set (pose_sketch Rig.channels) ----

    private static final class Chan {
        final Map<String, Double> v = new java.util.HashMap<>();

        Chan(RigJoints joints, Map<String, Double> rows) {
            for (Map.Entry<String, Double> e : rows.entrySet()) {
                String[] bits = e.getKey().split("\\.");
                RigJoints.Joint j = joints.joint(bits[0]);
                RigJoints.Axis a = j == null ? null : j.axis(bits[1]);
                if (a == null) continue;
                String side = bits[2];
                double val = a.sign() * e.getValue();
                if (a.mirrorFlip() && RigJoints.LEFT.equals(side)) val = -val;
                if (!a.px()) val = Math.toRadians(val);
                v.merge(bits[0] + "|" + side + "|" + a.channel().id, val, Double::sum);
            }
            glide(joints, rows);
        }

        double get(String joint, String side, String channel) {
            return v.getOrDefault(joint + "|" + side + "|" + channel, 0.0);
        }

        /** pose_sketch {@code _glide}: the shoulder slides with an arm the clip posed, unless it wrote the glide. */
        private void glide(RigJoints joints, Map<String, Double> rows) {
            RigJoints.Joint sh = joints.joint("shoulder");
            if (sh == null || sh.axis("glide") == null || sh.axis("elevation") == null) return;
            for (String side : new String[] {RigJoints.RIGHT, RigJoints.LEFT}) {
                boolean hasFlex = rows.containsKey(key("shoulder", "flexion", side)), hasAbd = rows.containsKey(key("shoulder", "abduction", side));
                if (!(hasFlex || hasAbd)) continue;
                double flex = rows.getOrDefault(key("shoulder", "flexion", side), 0.0), abd = rows.getOrDefault(key("shoulder", "abduction", side), 0.0);
                double g = RigShoulderGlide.glide(flex, abd), up = RigShoulderGlide.up(flex, abd);
                if (g != 0.0 && !rows.containsKey(key("shoulder", "glide", side))) {
                    v.merge("shoulder|" + side + "|shift_z", sh.axis("glide").sign() * Math.max(-2.0, Math.min(1.37, g)), Double::sum);
                }
                if (up > 1e-6) {
                    boolean hasShrug = rows.containsKey(key("shoulder", "elevation", side));
                    double shrug = hasShrug ? rows.get(key("shoulder", "elevation", side)) : 0.0;
                    double total = Math.min(2.57, Math.max(0.0, shrug) + up);
                    v.merge("shoulder|" + side + "|shift_y", sh.axis("elevation").sign() * (total - (hasShrug ? Math.max(0.0, shrug) : 0.0)), Double::sum);
                }
            }
        }
    }

    // ---- the figure (pose_sketch boxes_of, flat cubes, the pose's own ankle) ----

    /** The ground math's figure (foot -2.05..2.05, wide arm); kept as the 4-argument form the roll-parts log test reaches by reflection. */
    private static void figure(RigJoints joints, Chan c, Sink out, float[] bendXOverride) {
        figure(joints, c, out, bendXOverride, Draw.GROUND);
    }

    private static void figure(RigJoints joints, Chan c, Sink out, float[] bendXOverride, Draw draw) {
        double elbow = joints.joint("elbow").hingePx(), wrist = joints.joint("wrist").hingePx();
        double knee = joints.joint("knee").hingePx(), ankle = joints.joint("ankle").hingePx(), waist = joints.joint("waist").hingePx();
        boolean seamElbow = joints.joint("elbow").seam(), seamWrist = joints.joint("wrist").seam();
        String foreHinge = joints.joint("forearm").twistHinge() != null ? joints.joint("forearm").twistHinge() : joints.chains().get("right_arm").get(0);
        // the back: the waist's whole value spread over its hinges (twist chain B), else one hinge at the waist
        double[][] back; // at, bend_x share, bend_z share, twist share
        RigJoints.Spread sp = joints.joint("waist").spread();
        if (sp != null) {
            back = new double[sp.hinges().size()][];
            for (int i = 0; i < back.length; i++) back[i] = new double[] {sp.hinges().get(i), bendXOverride != null && bendXOverride.length == back.length ? bendXOverride[i] : sp.bendX().get(i), sp.bendZ().get(i), sp.twist().get(i)};
        } else {
            back = new double[][] {{waist, 1, 1, 1}};
        }
        double[] wb = {c.get("waist", "center", "bend_x"), c.get("waist", "center", "bend_z"), c.get("waist", "center", "twist")};
        double[] root = ident();
        double[] frame = root;
        double low = 12.0;
        for (double[] b : back) {
            double[] raw = {wb[0] * b[1], wb[1] * b[2], wb[2] * b[3]};
            out.box(frame, new double[] {-4, b[0], -2}, new double[] {4, low, 2});
            frame = mul(frame, hinge(0, b[0], 0, raw[0], raw[1], raw[2], false));
            low = b[0];
        }
        double[] upper = frame;
        out.box(upper, new double[] {-4, 0, -2}, new double[] {4, low, 2});
        double[] head = mul(upper, part(0, 0, 0, c.get("neck", "center", "xRot"), c.get("neck", "center", "yRot"), c.get("neck", "center", "zRot")));
        out.box(head, new double[] {-4, -8, -4}, new double[] {4, 0, 4});
        out.box(head, new double[] {-4.2, -8.2, -1.5}, new double[] {4.2, -5.0, 4.2});
        for (double ex : new double[] {-2.6, 1.2}) out.box(head, new double[] {ex, -4.6, -4.25}, new double[] {ex + 1.4, -3.4, -4.0});
        for (String side : new String[] {RigJoints.RIGHT, RigJoints.LEFT}) {
            boolean right = RigJoints.RIGHT.equals(side);
            double sx = right ? -1.0 : 1.0;
            boolean slim = draw.slim(); // a slim skin has both arms 3 px: right -2..1, left -1..2
            double x0 = right ? (slim ? -2.0 : -3.0) : -1.0, x1 = right ? 1.0 : (slim ? 2.0 : 3.0), cx = (x0 + x1) / 2;
            double sy = c.get("shoulder", side, "shift_y"), sz = c.get("shoulder", side, "shift_z");
            double[] arm = mul(upper, part(5.0 * sx - sx * RigShoulderGlide.inwardPx(-sz, -sy), 2.0 + sy, sz,
                    c.get("shoulder", side, "xRot"), c.get("shoulder", side, "yRot"), c.get("shoulder", side, "zRot")));
            arm = mul(arm, rotY(c.get("shoulder", side, "roll")));
            double[] eb = {c.get("elbow", side, "bend_x"), c.get("elbow", side, "bend_z"), foreHinge.equals("elbow") ? c.get("forearm", side, "twist") : 0.0};
            double[] hb = {c.get("wrist", side, "bend_x"), c.get("wrist", side, "bend_z"), foreHinge.equals("wrist") ? c.get("forearm", side, "twist") : 0.0};
            capSplit(joints, side + "_arm", eb, hb);
            double[] fore = mul(arm, hinge(cx, elbow, 0, eb[0], eb[1], eb[2], seamElbow));
            double[] hand = mul(fore, hinge(cx, wrist, 0, hb[0], hb[1], hb[2], seamWrist));
            out.box(arm, new double[] {x0, -2, -2}, new double[] {x1, elbow, 2});
            out.box(fore, new double[] {x0, elbow, -2}, new double[] {x1, wrist, 2});
            out.box(hand, new double[] {x0, wrist, -2}, new double[] {x1, 10, 2});
            double[] leg = mul(root, part(LEG_X_PX * sx, 12.0, 0.0, c.get("hip", side, "xRot"), c.get("hip", side, "yRot"), c.get("hip", side, "zRot")));
            leg = mul(leg, rotY(c.get("hip", side, "roll")));
            double[] shin = mul(leg, hinge(0, knee, 0, c.get("knee", side, "bend_x"), 0.0, 0.0, false));
            out.box(leg, new double[] {-2, 0, -2}, new double[] {2, knee, 2});
            double[] foot = mul(shin, hinge(0, ankle, 0, c.get("ankle", side, "bend_x"), c.get("ankle", side, "bend_z"), 0.0, false));
            out.box(shin, new double[] {-2, knee, -2}, new double[] {2, ankle, 2});
            double fg = draw.drawnFoot() ? 2.0 : 2.05; // the ground math's foot is grown by RigGroundMath.FOOT_GROW; the drawn leg cube is -2..2
            out.box(foot, new double[] {-fg, ankle, -fg}, new double[] {fg, 12, fg});
        }
    }

    /** joints.py {@code twist_cap_split} for the arm's two hinges (elbow {@code eb}, wrist {@code hb}, radians), in place. */
    private static void capSplit(RigJoints joints, String basePart, double[] eb, double[] hb) {
        for (RigJoints.Joint j : joints.joints().values()) {
            if (j.twistCap() == null || !"twist".equals(j.kind()) || j.twistHinge() == null) continue;
            boolean listed = false;
            for (List<String> names : j.parts().values()) {
                for (String p : names) listed |= basePart.equals(joints.overlayOf().getOrDefault(p, p));
            }
            if (!listed) continue;
            double[] th = hingeTriple(j.twistHinge(), eb, hb), ch = hingeTriple(j.twistCap().hinge(), eb, hb);
            if (th == null || ch == null) continue;
            double p = th[2], lim = Math.toRadians(j.twistCap().deg()), e = Math.max(-lim, Math.min(lim, p));
            ch[2] += e;
            th[2] = p - e;
        }
    }

    private static double[] hingeTriple(String name, double[] eb, double[] hb) {
        return "elbow".equals(name) ? eb : "wrist".equals(name) ? hb : null;
    }

    // ---- 3x4 row-major affines, as pose_sketch's ----

    private static double[] ident() {
        return new double[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0};
    }

    private static double[] mul(double[] a, double[] b) {
        double[] o = new double[12];
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) o[r * 4 + c] = a[r * 4] * b[c] + a[r * 4 + 1] * b[4 + c] + a[r * 4 + 2] * b[8 + c];
            o[r * 4 + 3] = a[r * 4] * b[3] + a[r * 4 + 1] * b[7] + a[r * 4 + 2] * b[11] + a[r * 4 + 3];
        }
        return o;
    }

    private static double[] chain(double[]... ms) {
        double[] o = ident();
        for (double[] m : ms) o = mul(o, m);
        return o;
    }

    private static double[] trans(double x, double y, double z) {
        return new double[] {1, 0, 0, x, 0, 1, 0, y, 0, 0, 1, z};
    }

    private static double[] rotX(double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new double[] {1, 0, 0, 0, 0, c, -s, 0, 0, s, c, 0};
    }

    private static double[] rotY(double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new double[] {c, 0, s, 0, 0, 1, 0, 0, -s, 0, c, 0};
    }

    private static double[] rotZ(double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new double[] {c, -s, 0, 0, s, c, 0, 0, 0, 0, 1, 0};
    }

    /** ModelPart.translateAndRotate: translate to the pivot, then rotationZYX. */
    private static double[] part(double px, double py, double pz, double xRot, double yRot, double zRot) {
        return chain(trans(px, py, pz), rotZ(zRot), rotY(yRot), rotX(xRot));
    }

    /** RigMath.hinge: the far segment's transform about the point (hx, hy, hz); a seam hinge turns the far piece after its bend. */
    private static double[] hinge(double hx, double hy, double hz, double bx, double bz, double twist, boolean seam) {
        double bend = Math.hypot(bx, bz);
        double ux = bend > 0 ? bx / bend : 1.0, uz = bend > 0 ? bz / bend : 0.0;
        double cb = Math.cos(bend), sb = Math.sin(bend), k = 1.0 - cb;
        double[] r = {cb + k * ux * ux, -sb * uz, k * ux * uz, 0, sb * uz, cb, -sb * ux, 0, k * ux * uz, sb * ux, cb + k * uz * uz, 0};
        return seam ? chain(trans(hx, hy, hz), rotY(twist), r, trans(-hx, -hy, -hz)) : chain(trans(hx, hy, hz), r, rotY(twist), trans(-hx, -hy, -hz));
    }
}
