package dev.movingcastle.castlelib.client.rig;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import dev.movingcastle.castlelib.rig.math.RigChain;
import dev.movingcastle.castlelib.rig.math.RigMath;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * PROVISIONAL(own-view-carry-pose) (lq-406 G5a, USER decisions.md:829 and :832): the own-view carry as a pose on the skeleton's joints, not a
 * {@code c_grip} offset. Pure (gson, JOML and the rig's own pure classes), so the headless tests reach it.
 *
 * <p>Three parts. (1) The pose data {@code assets/castlelib/rig/own_view_carry.json}, keyed like {@code holds} ({@code default},
 * {@code kind:wand}, {@code tag:<id>}, {@code item:<id>}; precedence item, wand, tag, default): per class the designer frame's TARGETS (wrist
 * place in eye space, forearm direction, optionally the hand's thumb axis, all authored for the right arm) and the frame's distance-free wrist
 * joints (forearm twist, wrist flexion, wrist deviation), so a redrawn frame replaces numbers only. (2) A pure forward-kinematics model
 * ({@link Fk}) of the arm exactly as the c80 own view draws it (the anchor, {@link RigOwnArm#chain} with a zero grip, the arm part's pivot,
 * the part's {@code rotateZYX}, the hinge chain from {@link RigMath#farFrame}): no segment is ever scaled, lengthened or offset (USER :832).
 * (3) A reach solver ({@link #solve}) that finds the shoulder angles and the elbow flexion, inside {@code joints.json}'s ranges, whose wrist
 * lands nearest the target, with the residual and a reachable flag; and {@link #toClip}, the pose as a held clip in the clip file format
 * ({@link AnimClipDef}) on the same hinge channels the third person plays.
 */
public final class RigOwnCarry {
    public static final String DEFAULT = "default", WAND = "kind:wand";
    /** The brief's reachable test: the wrist lands within this many model pixels of the target. */
    public static final double REACHABLE_PX = 0.5;
    /**
     * PROVISIONAL(own-view-carry-pose): how the solver trades the forearm's direction and the thumb axis against the wrist's distance when
     * the wrist cannot reach: each angle error (radians) counts as a distance of {@code LEVER_PX} times that angle, times the weight's root.
     * The wrist's distance stays first (a small weight); GUESS.
     */
    public static final double DIR_WEIGHT = 0.05, THUMB_WEIGHT = 0.05, LEVER_PX = 8.0;
    /**
     * PROVISIONAL(own-view-carry-pose), lane call (not a user ruling): the solver never hyperextends the elbow (the table allows -5): a carry
     * with the forearm bent backwards at full reach reads wrong, and 5 degrees of it gains the wrist under 0.02 px.
     */
    public static final double ELBOW_MIN_DEG = 0;
    /** The joint order of {@link Solution#joints}. */
    public static final String[] JOINT_NAMES = {"shoulder.flexion", "shoulder.abduction", "shoulder.internal_rotation", "elbow.flexion",
            "forearm.pronation", "wrist.flexion", "wrist.radial_deviation"};
    private static final float PX = 1F / 16F;
    private static final Set<String> FIELDS = Set.of("wrist_px", "forearm_dir", "thumb_axis", "twist", "flexion", "deviation", "target", "source", "shoulder", "elbow");

    private RigOwnCarry() {
    }

    // ---- the pose data ----

    /**
     * One class's pose, authored for the RIGHT arm (the left mirrors: x of the targets negates, the anatomical joint values stay).
     * {@code thumbAxis} may be null (the roll about the forearm is then free). {@code body} (lq-406 G5a3) may be null: the designer's body-arm
     * shoulder and elbow angles {forward lift, out to the side, internal turn, elbow flexion} (degrees, the convention of
     * {@code docs/concepts/combat-own-view/body/body_frames.py}; see {@link #fromBody}); when present the pose IS these joints and the wrist,
     * forearm and thumb targets are the check, when null the solver finds the four.
     */
    public record Entry(String key, double[] wristPx, double[] forearmDir, double[] thumbAxis, double twist, double flexion, double deviation, String target, double[] body) {
    }

    /** {@code skipped}: one named line per dropped entry or field. */
    public record Table(Map<String, Entry> entries, Entry dflt, List<String> skipped) {
        public static final Table EMPTY = new Table(Map.of(), null, List.of());
    }

    /** Parses the file's JSON (null or absent: empty); never throws. A bad entry or field is named in {@link Table#skipped}. */
    public static Table parse(JsonElement el, RigJoints joints) {
        List<String> skipped = new ArrayList<>();
        Map<String, Entry> out = new LinkedHashMap<>();
        Entry dflt = null;
        if (el == null) return Table.EMPTY;
        if (!el.isJsonObject()) return new Table(Map.of(), null, List.of("own_view_carry skipped: not an object"));
        for (Map.Entry<String, JsonElement> e : el.getAsJsonObject().entrySet()) {
            String key = e.getKey();
            if (key.startsWith("_")) continue;
            boolean ok = key.equals(DEFAULT) || key.equals(WAND) || key.startsWith("item:") || key.startsWith("tag:");
            if (!ok) {
                skipped.add("own_view_carry[" + key + "] skipped: the key is not default, kind:wand, tag:<id> or item:<id>");
                continue;
            }
            if (!e.getValue().isJsonObject()) {
                skipped.add("own_view_carry[" + key + "] skipped: not an object");
                continue;
            }
            Entry entry = entry(key, e.getValue().getAsJsonObject(), joints, skipped);
            if (entry == null) continue;
            if (key.equals(DEFAULT)) dflt = entry;
            else out.put(key, entry);
        }
        return new Table(out, dflt, List.copyOf(skipped));
    }

    private static Entry entry(String key, JsonObject o, RigJoints joints, List<String> skipped) {
        String at = "own_view_carry[" + key + "]";
        // lq-406 G5a2 (USER decisions.md:809, :811): one hold serves both views, so a pose can never carry one
        if (o.has("hold")) {
            skipped.add(at + " skipped: a pose cannot carry a hold (one hold serves both views: joints.json holds)");
            return null;
        }
        for (String f : o.keySet()) {
            if (!f.startsWith("_") && !FIELDS.contains(f)) skipped.add(at + "." + f + " dropped: unknown field");
        }
        double[] wrist = vec(o, "wrist_px", true, at, skipped), dir = vec(o, "forearm_dir", true, at, skipped), thumb = vec(o, "thumb_axis", false, at, skipped);
        if (wrist == null || dir == null) {
            skipped.add(at + " skipped: it needs wrist_px and forearm_dir, each three finite numbers (forearm_dir not zero)");
            return null;
        }
        RigJoints.Axis pron = joints.joint("forearm").axis("pronation"), flex = joints.joint("wrist").axis("flexion"), dev = joints.joint("wrist").axis("radial_deviation");
        double tw = num(o, "twist", at, skipped), fl = num(o, "flexion", at, skipped), de = num(o, "deviation", at, skipped);
        if (Double.isNaN(tw) || Double.isNaN(fl) || Double.isNaN(de)) return null;
        String bad = range("twist", tw, pron);
        if (bad == null) bad = range("flexion", fl, flex);
        if (bad == null) bad = range("deviation", de, dev);
        if (bad == null) {
            double fl0 = fl >= 0 ? flex.max() : -flex.min(), de0 = de >= 0 ? dev.max() : -dev.min();
            if ((fl / fl0) * (fl / fl0) + (de / de0) * (de / de0) > 1.0 + 1e-9) bad = "flexion " + fl + " with deviation " + de + " is outside the wrist ellipse (joints.json wrist_ellipse)";
        }
        if (bad != null) {
            skipped.add(at + " skipped: " + bad);
            return null;
        }
        String target = o.has("target") && o.get("target").isJsonPrimitive() ? o.get("target").getAsString() : "";
        double[] body = null;
        if (o.has("shoulder") || o.has("elbow")) {
            double[] sh = o.has("shoulder") ? vec(o, "shoulder", true, at, skipped) : null;
            double el = num(o, "elbow", at, skipped);
            if (sh == null || !o.has("elbow") || Double.isNaN(el)) {
                skipped.add(at + " skipped: shoulder (three numbers) and elbow go together");
                return null;
            }
            body = new double[] {sh[0], sh[1], sh[2], el};
        }
        return new Entry(key, wrist, dir, thumb, tw, fl, de, target, body);
    }

    private static String range(String what, double v, RigJoints.Axis ax) {
        return v < ax.min() || v > ax.max() ? what + " " + v + " is outside " + ax.id() + " " + ax.min() + ".." + ax.max() + " (joints.json)" : null;
    }

    private static double num(JsonObject o, String f, String at, List<String> skipped) {
        if (!o.has(f)) return 0;
        try {
            double v = o.get(f).getAsDouble();
            if (Double.isNaN(v) || Double.isInfinite(v)) throw new NumberFormatException();
            return v;
        } catch (RuntimeException ex) {
            skipped.add(at + "." + f + ": not a finite number; the entry is skipped");
            return Double.NaN;
        }
    }

    private static double[] vec(JsonObject o, String f, boolean required, String at, List<String> skipped) {
        if (!o.has(f)) return null;
        try {
            JsonArray a = o.getAsJsonArray(f);
            if (a.size() != 3) throw new IllegalArgumentException("not three numbers");
            double[] v = {a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()};
            for (double d : v) if (Double.isNaN(d) || Double.isInfinite(d)) throw new IllegalArgumentException("not finite");
            if (f.endsWith("_dir") || f.endsWith("_axis")) {
                double n = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
                if (n < 1e-9) throw new IllegalArgumentException("zero length");
                v[0] /= n;
                v[1] /= n;
                v[2] /= n;
            }
            return v;
        } catch (RuntimeException ex) {
            skipped.add(at + "." + f + (required ? "" : " dropped") + ": " + ex.getMessage());
            return null;
        }
    }

    // ---- forward kinematics ----

    /**
     * The arm as the c80 own view draws it, for a fixed set of joint values. Wide arm (cube x -3..1, or -1..3 for the left, y -2..10, z -2..2).
     * One instance holds scratch; build one per thread. Positions are eye space, model px (x right, y up, -z ahead); directions are unit.
     */
    public static final class Fk {
        private final RigJoints joints;
        private final RigChain chain;
        private final int f;
        private final String side;
        private final RigJoints.Axis shFlex, shAbd, shInt, elbow, pron, wFlex, wDev;
        private final int hElbow, hWrist;
        private final Matrix4f base;
        private final float[] hinges = new float[3 * RigChain.MAX_HINGES];
        private final float[] m16 = new float[16];
        private final Matrix4f part = new Matrix4f(), f1 = new Matrix4f(), f2 = new Matrix4f();
        public final Vector3f shoulder = new Vector3f(), elbowPos = new Vector3f(), wrist = new Vector3f(), forearm = new Vector3f(),
                thumb = new Vector3f(), handLong = new Vector3f(), palm = new Vector3f(), handCentre = new Vector3f();

        public Fk(RigJoints joints, RigChain chain, int f, double forwardBlocks) {
            this(joints, chain, f, forwardBlocks, 0F);
        }

        /** lq-406 G5c: {@code pitchDeg} the look's pitch (positive down); the arm hangs from the body, so the view moves, not the arm. */
        public Fk(RigJoints joints, RigChain chain, int f, double forwardBlocks, float pitchDeg) {
            this(joints, chain, f, forwardBlocks, pitchDeg, false);
        }

        /** lq-440 part A: {@code eyeOnNeck} puts the body frame on the two-hinge eye of {@code RigEye} (the draw's {@code bodyChainEye}). */
        public Fk(RigJoints joints, RigChain chain, int f, double forwardBlocks, float pitchDeg, boolean eyeOnNeck) {
            this.joints = joints;
            this.chain = chain;
            this.f = f;
            this.side = f > 0 ? "right" : "left";
            String partName = f > 0 ? "right_arm" : "left_arm";
            shFlex = joints.joint("shoulder").axis("flexion");
            shAbd = joints.joint("shoulder").axis("abduction");
            shInt = joints.joint("shoulder").axis("internal_rotation");
            elbow = joints.joint("elbow").axis("flexion");
            pron = joints.joint("forearm").axis("pronation");
            wFlex = joints.joint("wrist").axis("flexion");
            wDev = joints.joint("wrist").axis("radial_deviation");
            hElbow = joints.hingeIndex(partName, "elbow");
            hWrist = joints.hingeIndex(partName, "wrist");
            // lq-406 G5a3 (USER decisions.md:832): the arm hangs from the BODY's shoulder (RigOwnArm.bodyPartFrame), as the draw's bodyChain
            // places it; no idle bob: the shoulder angles are the pose's
            base = eyeOnNeck ? RigOwnArm.bodyPartFrameEye(new Matrix4f(), f, forwardBlocks, pitchDeg)
                    : RigOwnArm.bodyPartFrame(new Matrix4f(), f, forwardBlocks, pitchDeg);
        }

        public String side() {
            return side;
        }

        public Matrix4f partMatrix() {
            return part;
        }

        /** Poses the arm: anatomical degrees in {@link RigOwnCarry#JOINT_NAMES} order (no clamping here). */
        public Fk pose(double[] j) {
            return pose(j[0], j[1], j[2], j[3], j[4], j[5], j[6]);
        }

        public Fk pose(double sf, double sa, double si, double el, double tw, double wf, double wd) {
            float xr = shFlex.toChannel(side, sf), zr = shAbd.toChannel(side, sa), yr = shInt.toChannel(side, si);
            part.set(base).rotateZYX(zr, yr, xr);
            java.util.Arrays.fill(hinges, 0F);
            hinges[hElbow * 3 + elbow.channel().hingeSlot()] = elbow.toChannel(side, el);
            hinges[hWrist * 3 + pron.channel().hingeSlot()] = pron.toChannel(side, tw);
            hinges[hWrist * 3 + wFlex.channel().hingeSlot()] = wFlex.toChannel(side, wf);
            hinges[hWrist * 3 + wDev.channel().hingeSlot()] = wDev.toChannel(side, wd);
            RigMath.farFrame(chain, 1, hinges, m16);
            f1.set(m16);
            RigMath.farFrame(chain, 2, hinges, m16);
            f2.set(m16);
            part.transformPosition(shoulder.set(0F, 0F, 0F)).mul(16F); // shoulder pivot: the part's origin
            localCentre(f1, chain.hingeY(0), elbowPos);
            localCentre(f1, chain.hingeY(1), wrist);
            localCentre(f2, (chain.hingeY(1) + RigOwnViewScreen.BOX_HAND_Y) / 2F, handCentre);
            dir(f1, 0F, 1F, 0F, forearm);
            dir(f2, 0F, 1F, 0F, handLong);
            dir(f2, 0F, 0F, -1F, thumb);
            dir(f2, f, 0F, 0F, palm);
            return this;
        }

        private void localCentre(Matrix4f frame, float y, Vector3f out) {
            frame.transformPosition(out.set(chain.centreX, y, chain.centreZ)); // px, part space
            part.transformPosition(out.mul(PX)).mul(16F);
        }

        private void dir(Matrix4f frame, float x, float y, float z, Vector3f out) {
            frame.transformDirection(out.set(x, y, z));
            part.transformDirection(out).normalize();
        }

        /**
         * A point of the arm in the part's own px frame (as the cube is authored: y down from the pivot) carried by the hinges root-side of
         * {@code segment} (0: none, the upper arm; 1: the elbow, the forearm; 2: the elbow and the wrist, the hand), in eye space.
         */
        public Vector3f point(int segment, float x, float y, float z, Vector3f out) {
            out.set(x, y, z);
            if (segment == 1) f1.transformPosition(out);
            else if (segment >= 2) f2.transformPosition(out);
            part.transformPosition(out.mul(PX)).mul(16F);
            return out;
        }

        /** The hand segment's frame relative to the arm part's frame (blocks), as {@link RigHandFrame#composeSegment} gives the draw. */
        public boolean handFrame(Matrix4f out) {
            return new RigHandFrame().composeSegment(chain, hinges, chain.hingeCount(), 0F, 0F, 0F, 0F, out);
        }

        /** The forearm segment's frame relative to the arm part's frame (blocks). */
        public boolean forearmFrame(Matrix4f out) {
            return new RigHandFrame().composeSegment(chain, hinges, 1, 0F, 0F, 0F, 0F, out);
        }

        /** View space (blocks, as the draw has it) from the arm part's frame: the shoulder rotation included. */
        public Matrix4f partToView(Matrix4f out) {
            return out.set(part);
        }
    }

    // ---- the solver ----

    /**
     * {@code joints}: the seven values in {@link #JOINT_NAMES} order (degrees). {@code residualPx}: the wrist's distance from the target.
     * {@code dirErrDeg}, {@code thumbErrDeg}: the forearm direction's and the thumb axis's angle from their targets (NaN: no target).
     */
    public record Solution(double[] joints, double residualPx, boolean reachable, double dirErrDeg, double thumbErrDeg, double[] wrist) {
    }

    /**
     * The shoulder angles and elbow flexion (inside the table's ranges) whose wrist lands nearest the entry's target, for arm {@code f} (+1
     * right, -1 left: the targets mirror). The wrist joints are the entry's. The wrist's distance is minimised first; what is left is spent on the
     * forearm's direction and the thumb axis ({@link #DIR_WEIGHT}). Deterministic.
     */
    public static Solution solve(Entry e, RigJoints joints, RigChain chain, int f, double forwardBlocks) {
        Fk fk = new Fk(joints, chain, f, forwardBlocks);
        double[] tw = {f * e.wristPx[0], e.wristPx[1], e.wristPx[2]}, td = {f * e.forearmDir[0], e.forearmDir[1], e.forearmDir[2]};
        double[] tt = e.thumbAxis == null ? null : new double[] {f * e.thumbAxis[0], e.thumbAxis[1], e.thumbAxis[2]};
        RigJoints.Axis[] ax = {joints.joint("shoulder").axis("flexion"), joints.joint("shoulder").axis("abduction"),
                joints.joint("shoulder").axis("internal_rotation"), joints.joint("elbow").axis("flexion")};
        double[] lo = new double[4], hi = new double[4];
        for (int i = 0; i < 4; i++) {
            lo[i] = ax[i].min();
            hi[i] = ax[i].max();
        }
        lo[3] = Math.max(lo[3], ELBOW_MIN_DEG);
        java.util.function.ToDoubleFunction<double[]> cost = x -> {
            double pen = 0;
            double[] c = new double[4];
            for (int i = 0; i < 4; i++) {
                c[i] = Math.max(lo[i], Math.min(hi[i], x[i]));
                pen += (x[i] - c[i]) * (x[i] - c[i]);
            }
            fk.pose(c[0], c[1], c[2], c[3], e.twist, e.flexion, e.deviation);
            double dx = fk.wrist.x - tw[0], dy = fk.wrist.y - tw[1], dz = fk.wrist.z - tw[2];
            double v = dx * dx + dy * dy + dz * dz;
            double a = angle(fk.forearm, td) * LEVER_PX;
            v += DIR_WEIGHT * a * a;
            if (tt != null) {
                double b = angle(fk.thumb, tt) * LEVER_PX;
                v += THUMB_WEIGHT * b * b;
            }
            return v + 1e-3 * pen;
        };
        double best = Double.MAX_VALUE;
        double[] bx = null;
        for (double sf : new double[] {0, 45, 100}) {
            for (double sa : new double[] {0, 45, 100}) {
                for (double si : new double[] {-40, 0, 40}) {
                    for (double el : new double[] {10, 60, 110}) {
                        double[] x = nelderMead(cost, new double[] {sf, sa, si, el}, 20.0, 260);
                        double v = cost.applyAsDouble(x);
                        if (v < best) {
                            best = v;
                            bx = x;
                        }
                    }
                }
            }
        }
        bx = nelderMead(cost, bx, 4.0, 400);
        double[] j = new double[7];
        for (int i = 0; i < 4; i++) j[i] = Math.max(lo[i], Math.min(hi[i], bx[i]));
        j[4] = e.twist;
        j[5] = e.flexion;
        j[6] = e.deviation;
        fk.pose(j);
        double res = Math.sqrt(sq(fk.wrist.x - tw[0]) + sq(fk.wrist.y - tw[1]) + sq(fk.wrist.z - tw[2]));
        return new Solution(j, res, res <= REACHABLE_PX, Math.toDegrees(angle(fk.forearm, td)),
                tt == null ? Double.NaN : Math.toDegrees(angle(fk.thumb, tt)), new double[] {fk.wrist.x, fk.wrist.y, fk.wrist.z});
    }

    /**
     * lq-406 G5a3, PROVISIONAL(own-view-carry-pose) (USER decisions.md:832): the CONVENTION MAP from the designer's body-arm joints to the rig's.
     * The designer ({@code body_frames.chain}) turns the hanging arm by internal rotation about its own axis, THEN the lift to the side, THEN the
     * forward lift (the shoulder frame {@code Rx(sf) Rz(sg sa) Ry(sg sr)} in eye space, {@code sg} +1 right, -1 left); the rig's part rotates
     * {@code rotateZYX(z, y, x)} (x innermost). They are the same turn in different Euler orders, so the numbers do not carry over one for one:
     * in the part's frame (the eye frame turned by {@code rotZ(180)}, {@link RigOwnArm#bodyChain}) the designer's turn is
     * {@code Q = Rx(-sf) Rz(sg sa) Ry(-sg sr)}, and the rig's three channels are {@code Q}'s ZYX Euler angles (then {@code fromChannel} to
     * anatomical degrees). The elbow flexion, pronation, wrist flexion and deviation are the same numbers (hinge channels, same signs: tested).
     *
     * @return {shoulder flexion, abduction, internal rotation} in the rig's anatomical degrees for arm {@code side}
     */
    public static double[] fromBodyShoulder(RigJoints joints, int f, double sf, double sa, double sr) {
        String side = f > 0 ? "right" : "left";
        double sg = f;
        org.joml.Matrix3f q = new org.joml.Matrix3f().rotateX((float) Math.toRadians(-sf)).rotateZ((float) Math.toRadians(sg * sa))
                .rotateY((float) Math.toRadians(-sg * sr));
        org.joml.Vector3f e = q.getEulerAnglesZYX(new org.joml.Vector3f()); // x, y, z of rotateZYX(z, y, x)
        return new double[] {joints.joint("shoulder").axis("flexion").fromChannel(side, e.x), joints.joint("shoulder").axis("abduction").fromChannel(side, e.z),
                joints.joint("shoulder").axis("internal_rotation").fromChannel(side, e.y)};
    }

    /**
     * The entry's designer body-arm joints as a {@link Solution} (no search): the shoulder converted by {@link #fromBodyShoulder}, the elbow
     * and the entry's wrist joints as given, the residual the wrist's distance from the entry's wrist target (the check; {@code reachable} when
     * within {@link #REACHABLE_PX}). The entry must have {@code body}.
     */
    public static Solution fromBody(Entry e, RigJoints joints, RigChain chain, int f, double forwardBlocks) {
        Fk fk = new Fk(joints, chain, f, forwardBlocks);
        double[] sh = fromBodyShoulder(joints, f, e.body[0], e.body[1], e.body[2]);
        double[] j = {sh[0], sh[1], sh[2], e.body[3], e.twist, e.flexion, e.deviation};
        fk.pose(j);
        double[] tw = {f * e.wristPx[0], e.wristPx[1], e.wristPx[2]}, td = {f * e.forearmDir[0], e.forearmDir[1], e.forearmDir[2]};
        double res = Math.sqrt(sq(fk.wrist.x - tw[0]) + sq(fk.wrist.y - tw[1]) + sq(fk.wrist.z - tw[2]));
        double[] tt = e.thumbAxis == null ? null : new double[] {f * e.thumbAxis[0], e.thumbAxis[1], e.thumbAxis[2]};
        return new Solution(j, res, res <= REACHABLE_PX, Math.toDegrees(angle(fk.forearm, td)),
                tt == null ? Double.NaN : Math.toDegrees(angle(fk.thumb, tt)), new double[] {fk.wrist.x, fk.wrist.y, fk.wrist.z});
    }

    private static double sq(double v) {
        return v * v;
    }

    private static double angle(Vector3f a, double[] b) {
        double n = Math.sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2]);
        double c = (a.x * b[0] + a.y * b[1] + a.z * b[2]) / n;
        return Math.acos(Math.max(-1, Math.min(1, c)));
    }

    /** A small Nelder-Mead minimiser (deterministic). */
    static double[] nelderMead(java.util.function.ToDoubleFunction<double[]> fn, double[] x0, double step, int iters) {
        int n = x0.length;
        double[][] s = new double[n + 1][];
        double[] fv = new double[n + 1];
        s[0] = x0.clone();
        for (int i = 0; i < n; i++) {
            s[i + 1] = x0.clone();
            s[i + 1][i] += step;
        }
        for (int i = 0; i <= n; i++) fv[i] = fn.applyAsDouble(s[i]);
        for (int it = 0; it < iters; it++) {
            int lo = 0, hi = 0;
            for (int i = 1; i <= n; i++) {
                if (fv[i] < fv[lo]) lo = i;
                if (fv[i] > fv[hi]) hi = i;
            }
            int nh = lo;
            for (int i = 0; i <= n; i++) if (i != hi && fv[i] >= fv[nh]) nh = i;
            double[] c = new double[n];
            for (int i = 0; i <= n; i++) if (i != hi) for (int k = 0; k < n; k++) c[k] += s[i][k] / n;
            double[] r = along(c, s[hi], -1.0);
            double fr = fn.applyAsDouble(r);
            if (fr < fv[lo]) {
                double[] ex = along(c, s[hi], -2.0);
                double fe = fn.applyAsDouble(ex);
                if (fe < fr) {
                    s[hi] = ex;
                    fv[hi] = fe;
                } else {
                    s[hi] = r;
                    fv[hi] = fr;
                }
            } else if (fr < fv[nh]) {
                s[hi] = r;
                fv[hi] = fr;
            } else {
                double[] co = fr < fv[hi] ? along(c, r, 0.5) : along(c, s[hi], 0.5);
                double fc = fn.applyAsDouble(co);
                if (fc < Math.min(fr, fv[hi])) {
                    s[hi] = co;
                    fv[hi] = fc;
                } else {
                    for (int i = 0; i <= n; i++) {
                        if (i == lo) continue;
                        for (int k = 0; k < n; k++) s[i][k] = s[lo][k] + 0.5 * (s[i][k] - s[lo][k]);
                        fv[i] = fn.applyAsDouble(s[i]);
                    }
                }
            }
        }
        int lo = 0;
        for (int i = 1; i <= n; i++) if (fv[i] < fv[lo]) lo = i;
        return s[lo];
    }

    /** {@code c + t * (p - c)} (t -1: the reflection of p through c). */
    private static double[] along(double[] c, double[] p, double t) {
        double[] o = new double[c.length];
        for (int k = 0; k < c.length; k++) o[k] = c[k] + t * (p[k] - c[k]);
        return o;
    }

    // ---- the pose as a clip, and its channels ----

    /**
     * The pose as a held clip in the clip file format (one key, {@code loop: hold}, {@code view: first}) on the same joint channels the third
     * person plays: shoulder flexion, abduction and internal rotation, elbow flexion, forearm pronation, wrist flexion and radial deviation, and
     * shoulder glide and elevation at 0 (the solver's arm has no clavicle motion, so the draw must add none). Null when the parser refuses it
     * (one WARN naming {@code source}).
     */
    public static AnimClipDef toClip(Solution s, RigJoints joints, String sideName, String source) {
        JsonObject root = new JsonObject();
        root.addProperty("format", 1);
        root.addProperty("layer", "action");
        root.addProperty("mode", "set");
        root.addProperty("length", 1);
        root.addProperty("loop", "hold");
        root.addProperty("view", "first");
        JsonArray rows = new JsonArray();
        String[][] names = {{"shoulder", "flexion"}, {"shoulder", "abduction"}, {"shoulder", "internal_rotation"}, {"elbow", "flexion"},
                {"forearm", "pronation"}, {"wrist", "flexion"}, {"wrist", "radial_deviation"}};
        for (int i = 0; i < names.length; i++) rows.add(row(names[i][0], names[i][1], sideName, "deg", s.joints[i]));
        rows.add(row("shoulder", "glide", sideName, "px", 0));
        rows.add(row("shoulder", "elevation", sideName, "px", 0));
        JsonObject key = new JsonObject();
        key.addProperty("t", 0);
        key.add("rows", rows);
        JsonArray keys = new JsonArray();
        keys.add(key);
        root.add("keys", keys);
        return AnimClipDef.parse(root, joints, source);
    }

    private static JsonObject row(String joint, String axis, String side, String unit, double v) {
        JsonObject r = new JsonObject();
        r.addProperty("joint", joint);
        r.addProperty("axis", axis);
        r.addProperty("side", side);
        r.addProperty(unit, v);
        return r;
    }

    /** One clip channel with everything resolved once, as the animation player does: no string work per frame. */
    public record Row(RigJoints.Axis axis, String side, int part, RigJoints.Channel channel, int hinge, double value) {
    }

    /** The clip's rows resolved for {@code sideName} ({@code right} or {@code left}); the value is the held pose (clip time 0). */
    public static Row[] rows(AnimClipDef clip, RigJoints joints, String sideName) {
        Row[] out = new Row[clip.channelCount()];
        for (int c = 0; c < out.length; c++) {
            RigJoints.Joint joint = joints.joint(clip.joint(c));
            RigJoints.Axis axis = joint.axis(clip.axis(c));
            int p = -1;
            for (String name : joint.parts().get(sideName)) {
                p = RigHingeTable.partIndex(name);
                if (p >= 0) break;
            }
            RigJoints.Channel ch = axis.channel();
            int h = ch.hinge ? joints.hingeIndex(RigHingeTable.PARTS[p], joint.id()) : -1;
            out[c] = new Row(axis, sideName, p, ch, h, clip.sampleChannel(c, 0));
        }
        return out;
    }

    /** Writes the held pose into a pose event's channels (clamped to the table, as every source's rows are). */
    public static void apply(Row[] rows, RigChannels out) {
        for (Row r : rows) RigPoseMath.applyResolved(out, r.axis, r.side, r.part, r.channel, r.hinge, r.value, false);
    }

    /**
     * lq-440g (USER decisions.md:934): {@link #apply(Row[], RigChannels)}, then, only when the ground probe asks for something, the arm's answer to it
     * ({@link CarryGroundAnswer}). With {@code CarryGroundMath.Request.NONE} this is the two-argument apply, bit for bit.
     */
    public static void apply(Row[] rows, RigChannels out, dev.movingcastle.castlelib.rig.CarryGroundMath.Request req, boolean leftArm) {
        apply(rows, out);
        if (req != null && !req.isNone()) CarryGroundAnswer.apply(req, out, leftArm);
    }
}
