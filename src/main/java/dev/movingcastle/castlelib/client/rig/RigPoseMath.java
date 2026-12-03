package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;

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

    private static void one(RigJoints joints, RigChannels out, RigJoints.Joint joint, RigJoints.Axis axis, String side,
                            double degrees, boolean add) {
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
        return Math.max(axis.min(), Math.min(axis.max(), value));
    }

    /** {@code current + delta}, kept from passing a limit that {@code current} had not already passed. */
    public static double clampAdd(RigJoints.Axis axis, double current, double delta) {
        double r = current + delta;
        if (delta > 0 && r > axis.max()) r = Math.max(current, axis.max());
        else if (delta < 0 && r < axis.min()) r = Math.min(current, axis.min());
        return r;
    }
}
