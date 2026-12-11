package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;

import java.util.Arrays;
import java.util.List;

/**
 * Rig P1: stored hinge channel values per base part, root-out triples (bend_x, bend_z, twist, radians), as written to the
 * parts' {@link RigPart} hinges. Anatomical values go through {@link RigJoints.Axis#toChannel} (sign and the left-side
 * mirror) when stored. Pure (no Minecraft classes), so the headless tests reach it. Not thread-safe (client thread).
 */
public final class RigHingeTable {
    /** Base parts, the vanilla PlayerModel names joints.json uses. */
    public static final String[] PARTS = {"head", "body", "right_arm", "left_arm", "right_leg", "left_leg"};
    public static final int MAX_HINGES = 6;
    /** Hinges the humanoid parts use (elbow, wrist and the hand-grip turn bound to the wrist; 2 before hand-grip-axis): the layout of the pose snapshot and the hinge push. */
    public static final int BASE_HINGES = 3;

    private final float[] hinge = new float[PARTS.length * MAX_HINGES * 3];
    private final boolean[] set = new boolean[PARTS.length];

    public static int partIndex(String part) {
        for (int i = 0; i < PARTS.length; i++) {
            if (PARTS[i].equals(part)) return i;
        }
        return -1;
    }

    /** Stores one hinge channel value (already a channel value) of {@code jointId} on base part {@code part}. */
    public void put(RigJoints joints, int part, String jointId, RigJoints.Channel channel, float value) {
        if (!channel.hinge) throw new IllegalArgumentException("channel " + channel.id + " is not a hinge channel");
        int h = joints.hingeIndex(PARTS[part], jointId);
        if (h < 0 || h >= MAX_HINGES) throw new IllegalArgumentException("part " + PARTS[part] + " has no hinge for " + jointId);
        hinge[(part * MAX_HINGES + h) * 3 + channel.hingeSlot()] = value;
        set[part] = true;
    }

    /**
     * Stores an anatomical value (degrees) of a hinge axis. {@code side}: right, left, both, or null/""/center for the
     * waist. Throws IllegalArgumentException on an unknown joint, axis or side, or a non-hinge axis.
     */
    public void setAnatomical(RigJoints joints, String jointId, String axisId, String side, double degrees) {
        RigJoints.Joint joint = joints.joint(jointId);
        if (joint == null) throw new IllegalArgumentException("unknown joint " + jointId);
        RigJoints.Axis axis = joint.axis(axisId);
        if (axis == null) throw new IllegalArgumentException("joint " + jointId + " has no axis " + axisId);
        String s = side == null || side.isEmpty() ? RigJoints.CENTER : side;
        if ("both".equals(s)) {
            setSide(joints, joint, axis, RigJoints.RIGHT, degrees);
            setSide(joints, joint, axis, RigJoints.LEFT, degrees);
        } else {
            setSide(joints, joint, axis, s, degrees);
        }
    }

    private void setSide(RigJoints joints, RigJoints.Joint joint, RigJoints.Axis axis, String side, double degrees) {
        List<String> parts = joint.parts().get(side);
        if (parts == null) throw new IllegalArgumentException("joint " + joint.id() + " has no side " + side);
        int p = -1;
        for (String name : parts) {
            p = partIndex(name);
            if (p >= 0) break;
        }
        if (p < 0) throw new IllegalArgumentException("joint " + joint.id() + " side " + side + " moves no base part");
        put(joints, p, joint.id(), axis.channel(), axis.toChannel(side, degrees));
    }

    /** Stored value: part index, hinge index, slot (0 bend_x, 1 bend_z, 2 twist). */
    public float value(int part, int hingeIndex, int slot) {
        return hinge[(part * MAX_HINGES + hingeIndex) * 3 + slot];
    }

    /** True when any hinge value of the part was stored since the last {@link #clear()}. */
    public boolean has(int part) {
        return set[part];
    }

    /** Copies the part's root-out triples into {@code out}, as many as fit (the hinge write pushes the first {@link #BASE_HINGES}). */
    public void hinges(int part, float[] out) {
        System.arraycopy(hinge, part * MAX_HINGES * 3, out, 0, Math.min(out.length, MAX_HINGES * 3));
    }

    public void clear() {
        Arrays.fill(hinge, 0F);
        Arrays.fill(set, false);
    }
}
