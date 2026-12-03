package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;

import java.util.ArrayList;
import java.util.List;

/**
 * Rig P4d: the run-time half of the {@code rules} of {@code joints.json}: the coupled hip/knee limit and the waist and
 * wrist ellipses, applied after the pose event, the P4b modifiers and the bands, before the self-collision clamp. Pure
 * (no Minecraft classes), so the headless tests reach it.
 *
 * <p>Card R3: only what Castle Lib set this frame is touched. {@code written} has bit {@link #bit} for every channel a
 * setter wrote ({@link RigPoseEvent}, {@link RigChannelArray} keep it); a rule whose limited channel(s) are not set
 * leaves the pose alone, so vanilla's walking, looking and swimming are never clamped. The rules are resolved to part,
 * channel and hinge indices once per joint table; a frame allocates nothing.
 *
 * <p>An ellipse takes each half-axis from the side its value falls on (flexion or extension limit, radial or ulnar
 * limit) and, when the point lies outside, scales both values along the ray from neutral onto the ellipse. A coupled
 * limit caps the written channel at the {@code then} max when the other joint's value passes the {@code when} test, else
 * at the {@code else} max.
 */
public final class RigPoseLimits {
    private static final double EPS = 1e-6; // of the ellipse norm: float32 channel values sit just over an edge at a limit

    private static final double TOL = 0.01; // degrees: a knee set to exactly 30 reads back 29.99999 from float32 (as limit_lint.LIMIT_EPS)

    private RigPoseLimits() {
    }

    /** Bit of one channel of one base part ({@link RigHingeTable#PARTS} index) in a written mask. */
    public static long bit(int part, RigJoints.Channel channel) {
        return 1L << (part * 9 + channel.ordinal()); // 9 channels per part since twist chain C (6 parts: 54 bits)
    }

    /** A joint axis resolved to where its value lives. */
    private record Slot(int part, RigJoints.Channel channel, int hinge, RigJoints.Axis axis, String side) {
        double anatomical(RigChannels c) {
            return axis.fromChannel(side, c.channel(part, channel, hinge));
        }

        void write(RigChannels c, double v) {
            c.channel(part, channel, hinge, axis.toChannel(side, v));
        }

        long bit() {
            return RigPoseLimits.bit(part, channel);
        }
    }

    private record Coupled(Slot target, Slot knee, String op, double value, double thenMax, double elseMax) {
    }

    private record Ellipse(Slot a, Slot b) {
    }

    /** lq-226: one ankle's inversion slot, its leg part, the hinge height and the axis maximum, for {@link RigAnkleStance}. */
    private record Stance(Slot inversion, int leg, boolean left, double hingePx, double maxDeg, Slot hip, Slot knee,
                          int other) {
        /** Ankle z of this leg, from its hip and knee flexion (null slots: straight leg). */
        double ankleZ(RigChannels c) {
            double f = hip == null ? 0.0 : hip.anatomical(c);
            double k = knee == null ? 0.0 : knee.anatomical(c);
            return RigAnkleStance.ankleZ(f, k, hingePx);
        }
    }

    private record Compiled(RigJoints joints, Coupled[] coupled, Ellipse[] ellipses, Stance[] stances) {
    }

    private static volatile Compiled cache;

    private static Compiled compiled(RigJoints joints) {
        Compiled c = cache;
        if (c != null && c.joints == joints) return c;
        List<Coupled> cl = new ArrayList<>();
        List<Ellipse> el = new ArrayList<>();
        for (RigJoints.Rule r : joints.rules()) {
            int before = cl.size() + el.size();
            compileRule(joints, r, cl, el);
            if (cl.size() + el.size() == before) {
                org.slf4j.LoggerFactory.getLogger("castlelib").warn(
                        "[castlelib] rig joints.json rule {} compiled to nothing (unknown joint, axis or type); it is not applied in game", r);
            }
        }
        List<Stance> sl = new ArrayList<>();
        RigJoints.Joint ankle = joints.joint("ankle");
        if (ankle != null && !Float.isNaN(ankle.hingePx())) {
            for (String side : ankle.parts().keySet()) {
                Slot s = slot(joints, "ankle", "inversion", side);
                if (s != null && s.channel == RigJoints.Channel.BEND_Z && s.axis.max() > 0) {
                    sl.add(new Stance(s, s.part, RigJoints.LEFT.equals(side), ankle.hingePx(), s.axis.max(),
                            slot(joints, "hip", "flexion", side), slot(joints, "knee", "flexion", side), -1));
                }
            }
            for (int i = 0; i < sl.size(); i++) { // pair each ankle with the other side's
                for (int j = 0; j < sl.size(); j++) {
                    Stance a = sl.get(i);
                    if (j != i && sl.get(j).left != a.left) {
                        sl.set(i, new Stance(a.inversion, a.leg, a.left, a.hingePx, a.maxDeg, a.hip, a.knee, j));
                        break;
                    }
                }
            }
        }
        c = new Compiled(joints, cl.toArray(new Coupled[0]), el.toArray(new Ellipse[0]), sl.toArray(new Stance[0]));
        cache = c;
        return c;
    }

    private static void compileRule(RigJoints joints, RigJoints.Rule r, List<Coupled> cl, List<Ellipse> el) {
        {
            if ("coupled_limit".equals(r.type())) {
                RigJoints.Joint then = joints.joint(r.thenJoint());
                if (then == null || joints.joint(r.whenJoint()) == null) return;
                for (String side : then.parts().keySet()) {
                    Slot t = slot(joints, r.thenJoint(), r.thenAxis(), side);
                    Slot w = slot(joints, r.whenJoint(), r.whenAxis(), r.sameSide() ? side : RigJoints.CENTER);
                    if (t != null && w != null) cl.add(new Coupled(t, w, r.whenOp(), r.whenValue(), r.thenMax(), r.elseMax()));
                }
            } else if ("ellipse".equals(r.type()) && r.axes().size() == 2) {
                RigJoints.Joint j = joints.joint(r.joint());
                if (j == null) return;
                for (String side : j.parts().keySet()) {
                    Slot a = slot(joints, r.joint(), r.axes().get(0), side);
                    Slot b = slot(joints, r.joint(), r.axes().get(1), side);
                    if (a != null && b != null) el.add(new Ellipse(a, b));
                }
            }
        }
    }

    private static Slot slot(RigJoints joints, String jointId, String axisId, String side) {
        RigJoints.Joint j = joints.joint(jointId);
        if (j == null) return null;
        RigJoints.Axis axis = j.axis(axisId);
        List<String> names = j.parts().get(side);
        if (axis == null || names == null) return null;
        int p = -1;
        for (String n : names) {
            p = RigHingeTable.partIndex(n);
            if (p >= 0) break;
        }
        if (p < 0) return null;
        int h = -1;
        if (axis.channel().hinge) {
            h = joints.hingeIndex(RigHingeTable.PARTS[p], jointId);
            if (h < 0 || h >= RigHingeTable.MAX_HINGES) return null;
        }
        return new Slot(p, axis.channel(), h, axis, side);
    }

    /**
     * Applies the rules to {@code c}. {@code written}: the channels Castle Lib set this frame ({@link #bit}); 0 returns at
     * once. A coupled limit moves its channel only if written. An ellipse acts when either axis was written and then scales
     * both (the other is zero unless Castle Lib set it: hinge channels are never vanilla's).
     */
    public static void apply(RigJoints joints, RigChannels c, long written) {
        apply(joints, c, written, false);
    }

    /** As {@link #apply(RigJoints, RigChannels, long)}; {@code boots}: the outer armour layer grows the feet (stance cap). */
    public static void apply(RigJoints joints, RigChannels c, long written, boolean boots) {
        if (written == 0L || joints == null) return;
        Compiled k = compiled(joints);
        for (Coupled r : k.coupled) {
            if ((written & r.target.bit()) == 0L) continue;
            double v = r.target.anatomical(c);
            double w = r.knee.anatomical(c);
            boolean hit = switch (r.op) {
                case ">=" -> w >= r.value - TOL;
                case ">" -> w > r.value + TOL;
                case "<=" -> w <= r.value + TOL;
                default -> w < r.value - TOL;
            };
            double max = hit ? r.thenMax : r.elseMax;
            if (v > max + TOL) r.target.write(c, max);
        }
        for (Ellipse e : k.ellipses) {
            if ((written & (e.a.bit() | e.b.bit())) == 0L) continue;
            double va = e.a.anatomical(c), vb = e.b.anatomical(c);
            double la = va >= 0 ? e.a.axis.max() : -e.a.axis.min();
            double lb = vb >= 0 ? e.b.axis.max() : -e.b.axis.min();
            if (la <= 0 || lb <= 0) continue; // a zero limit on that side: the range clamp already holds it
            double n2 = (va / la) * (va / la) + (vb / lb) * (vb / lb);
            if (n2 <= 1.0 + EPS) continue;
            double s = 1.0 / Math.sqrt(n2);
            e.a.write(c, va * s);
            e.b.write(c, vb * s);
        }
        for (Stance st : k.stances) { // lq-226: inversion stops before the feet touch, while they stand side by side
            if ((written & st.inversion.bit()) == 0L) continue;
            double inv = st.inversion.anatomical(c);
            if (inv <= TOL) continue; // eversion and rest are never capped
            double out = Math.toDegrees(c.channel(st.leg, RigJoints.Channel.Z_ROT, -1));
            double gap = st.other < 0 ? 0.0 : st.ankleZ(c) - k.stances[st.other].ankleZ(c);
            double cap = RigAnkleStance.maxInversion(st.left ? -out : out, st.hingePx, boots, st.maxDeg, gap);
            if (inv > cap + TOL) st.inversion.write(c, cap);
        }
    }
}
