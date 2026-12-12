package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.SoftLimit;

import java.util.List;

/**
 * Rig P2: the anatomical setters of {@link RigPoseEvent}, pure (no Minecraft classes) so the headless tests reach them.
 * A value in anatomical degrees (px for {@code shift_y}) is clamped to the joint table's range, converted with the axis
 * sign and the left-side mirror ({@link RigJoints.Axis#toChannel}) and written to the part's channel.
 *
 * <p>Clamp (card R3, clamp only what Castle Lib adds): {@code set} clamps the value to [min, max]. {@code add} adds to the
 * current value (vanilla's angle, or what an earlier listener wrote) and clamps only the added part: the result may not
 * pass a limit the current value had not already passed (a vanilla pose beyond the table stays where vanilla put it).
 * The coupled and ellipse rules of {@code joints.json} (hip/knee, waist and wrist ellipses) are applied after the event by {@link RigPoseLimits} (P4d), not here.
 */
public final class RigPoseMath {
    private RigPoseMath() {
    }

    /**
     * Sets ({@code add} false) or adds to one axis. {@code side}: right, left, both, or null / "" / center for joints
     * without sides. Throws IllegalArgumentException on an unknown joint, axis or side, a side that moves no base part,
     * a hinge the part lacks, or a NaN value.
     */
    public static void apply(RigJoints joints, RigChannels out, String jointId, String axisId, String side,
                             double degrees, boolean add) {
        if (Double.isNaN(degrees)) throw new IllegalArgumentException("NaN for " + jointId + "." + axisId);
        RigJoints.Joint joint = joints.joint(jointId);
        if (joint == null) throw new IllegalArgumentException("unknown joint " + jointId);
        RigJoints.Axis axis = joint.axis(axisId);
        if (axis == null) throw new IllegalArgumentException("joint " + jointId + " has no axis " + axisId);
        String s = side == null || side.isEmpty() ? RigJoints.CENTER : side;
        if ("both".equals(s)) {
            one(joints, out, joint, axis, RigJoints.RIGHT, degrees, add);
            one(joints, out, joint, axis, RigJoints.LEFT, degrees, add);
        } else {
            one(joints, out, joint, axis, s, degrees, add);
        }
    }

    /**
     * Rig P4a: the current anatomical value of one axis on one concrete side ({@code right}, {@code left}, or center /
     * null for joints without sides): what {@code add} reads as the current value. Same exceptions as {@link #apply}.
     */
    public static double read(RigJoints joints, RigChannels out, String jointId, String axisId, String side) {
        RigJoints.Joint joint = joints.joint(jointId);
        if (joint == null) throw new IllegalArgumentException("unknown joint " + jointId);
        RigJoints.Axis axis = joint.axis(axisId);
        if (axis == null) throw new IllegalArgumentException("joint " + jointId + " has no axis " + axisId);
        String s = side == null || side.isEmpty() ? RigJoints.CENTER : side;
        if (axis.channel().isRoot()) return readResolved(out, axis, RigJoints.CENTER, -1, axis.channel(), -1);
        List<String> parts = joint.parts().get(s);
        if (parts == null) throw new IllegalArgumentException("joint " + jointId + " has no side " + s);
        int p = -1;
        for (String name : parts) {
            p = RigHingeTable.partIndex(name);
            if (p >= 0) break;
        }
        if (p < 0) throw new IllegalArgumentException("joint " + jointId + " side " + s + " moves no base part");
        RigJoints.Channel ch = axis.channel();
        int h = -1;
        if (ch.hinge) {
            h = joints.hingeIndex(RigHingeTable.PARTS[p], jointId);
            if (h < 0 || h >= RigHingeTable.MAX_HINGES)
                throw new IllegalArgumentException("part " + RigHingeTable.PARTS[p] + " has no hinge for " + jointId);
        }
        return axis.fromChannel(s, out.channel(p, ch, h));
    }

    /**
     * Animation batch 0: where the root joint's six values live (a {@link RigChannels} that also implements this takes
     * writes to joint {@code root}; the pose event does). Index = {@code channel.ordinal() - ROOT_SHIFT_X.ordinal()}: shift x,
     * y, z (px), yaw, pitch, roll (radians).
     */
    public interface RootAcc {
        float root(int i);

        void root(int i, float value);
    }

    /** Index of a root channel in a {@link RootAcc}. */
    public static int rootIndex(RigJoints.Channel ch) {
        return ch.ordinal() - RigJoints.Channel.ROOT_SHIFT_X.ordinal();
    }

    private static float readRaw(RigChannels out, int part, RigJoints.Channel ch, int hinge) {
        if (ch.isRoot()) return rootAcc(out).root(rootIndex(ch));
        return out.channel(part, ch, hinge);
    }

    private static void writeRaw(RigChannels out, int part, RigJoints.Channel ch, int hinge, float v) {
        if (ch.isRoot()) rootAcc(out).root(rootIndex(ch), v);
        else out.channel(part, ch, hinge, v);
    }

    private static RootAcc rootAcc(RigChannels out) {
        if (out instanceof RootAcc r) return r;
        throw new IllegalArgumentException("these channels take no root values");
    }

    /**
     * Animation batch 0, the resolved fast path: the current anatomical value of one axis where {@code part}, {@code ch} and
     * {@code hinge} were looked up once ({@code part} -1 and {@code hinge} -1 for root and vanilla channels). No string work.
     */
    public static double readResolved(RigChannels out, RigJoints.Axis axis, String side, int part, RigJoints.Channel ch, int hinge) {
        return axis.fromChannel(side, readRaw(out, part, ch, hinge));
    }

    /**
     * The resolved twin of {@link #apply} for one concrete side: sets ({@code add} false: clamped to the range) or adds
     * ({@code add} true: only the added part is clamped), exactly as the string path does after its lookups.
     */
    public static void applyResolved(RigChannels out, RigJoints.Axis axis, String side, int part, RigJoints.Channel ch, int hinge,
                                     double degrees, boolean add) {
        double v;
        if (add) {
            double cur = axis.fromChannel(side, readRaw(out, part, ch, hinge));
            v = clampAdd(axis, cur, degrees);
        } else {
            v = clampSet(axis, degrees);
        }
        writeRaw(out, part, ch, hinge, axis.toChannel(side, v));
    }

    private static void one(RigJoints joints, RigChannels out, RigJoints.Joint joint, RigJoints.Axis axis, String side,
                            double degrees, boolean add) {
        if (axis.channel().isRoot()) { // the root joint: six accumulators, never a model part
            applyResolved(out, axis, RigJoints.CENTER, -1, axis.channel(), -1, degrees, add);
            return;
        }
        List<String> parts = joint.parts().get(side);
        if (parts == null) throw new IllegalArgumentException("joint " + joint.id() + " has no side " + side);
        int p = -1;
        for (String name : parts) {
            p = RigHingeTable.partIndex(name);
            if (p >= 0) break;
        }
        if (p < 0) throw new IllegalArgumentException("joint " + joint.id() + " side " + side + " moves no base part");
        RigJoints.Channel ch = axis.channel();
        int h = -1;
        if (ch.hinge) {
            h = joints.hingeIndex(RigHingeTable.PARTS[p], joint.id());
            if (h < 0 || h >= RigHingeTable.MAX_HINGES)
                throw new IllegalArgumentException("part " + RigHingeTable.PARTS[p] + " has no hinge for " + joint.id());
        }
        double v;
        if (add) {
            double cur = axis.fromChannel(side, out.channel(p, ch, h));
            v = clampAdd(axis, cur, degrees);
        } else {
            v = clampSet(axis, degrees);
        }
        out.channel(p, ch, h, axis.toChannel(side, v));
    }

    /** The value clamped to the axis range. */
    public static double clampSet(RigJoints.Axis axis, double value) {
        if (axis.free()) return value; // PROVISIONAL(dodge-roll-v1): a free axis (the root's rotations) has no range
        return Math.max(axis.min(), Math.min(axis.max(), value));
    }

    /**
     * {@code current + delta}, kept from passing a limit that {@code current} had not already passed. M1c: eased in the last
     * {@link SoftLimit#KNEE_DEG} degrees instead of stopping dead.
     */
    public static double clampAdd(RigJoints.Axis axis, double current, double delta) {
        if (axis.free()) return current + delta; // PROVISIONAL(dodge-roll-v1): exempt from the soft limit
        return SoftLimit.add(current, delta, axis.min(), axis.max(), SoftLimit.KNEE_DEG);
    }
}
