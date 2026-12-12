package dev.movingcastle.castlelib.client.anim;

import dev.movingcastle.castlelib.client.rig.RigHingeTable;
import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import dev.movingcastle.castlelib.rig.anim.AnimGroups;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Animation batch 0 part B: a clip resolved against the joint table, once, for both handednesses. Each entry is one
 * concrete write: the clip channel it samples, the base part index, channel, hinge index, axis and concrete side
 * ({@code right}, {@code left}, {@code center}), and the group it moves. The per-frame apply therefore does no string
 * work and no map lookup. A row outside the clip's declared mask is not an entry (the mask is a filter), and a row the
 * table cannot place (no such side, no base part, no hinge) is dropped with one WARN. Pure (no Minecraft classes).
 */
public final class ResolvedClip {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");

    /** Struct of arrays, one slot per entry. */
    public static final class Entries {
        public final int n;
        public final int[] chan, part, hinge, group;
        public final RigJoints.Channel[] channel;
        public final RigJoints.Axis[] axis;
        public final String[] side;
        public final boolean[] angle;
        /** True for a centre row of a {@code mirror_centre} clip on a lateral axis, for a left-handed player: the sampled value is negated. */
        public final boolean[] flip;
        /** DECIDED(backstep-look, USER 2026-12-12 "It passes"): true for a row of a joint the clip lists in {@code add_joints}: it is added onto the pose even though the clip is in set mode. */
        public final boolean[] add;
        /** PROVISIONAL(keys-beyond-stance): true for the waist's rotation_right row (the chest's turn against the hips, which the head keys' yaw reads beyond the stance). */
        public final boolean[] chest;
        /** PROVISIONAL(keys-beyond-stance): true when the clip writes a root rotation row or the waist's rotation_right (a chest turn); set by the build. */
        private boolean turns;

        /** PROVISIONAL(keys-beyond-stance): true when an entry turns the chest (a root rotation row or the waist's rotation_right): {@link SliceKeyTurn} replays only such clips. */
        public boolean turns() {
            return turns;
        }

        Entries(int n) {
            this.n = n;
            chan = new int[n];
            part = new int[n];
            hinge = new int[n];
            group = new int[n];
            channel = new RigJoints.Channel[n];
            axis = new RigJoints.Axis[n];
            side = new String[n];
            angle = new boolean[n];
            flip = new boolean[n];
            add = new boolean[n];
            chest = new boolean[n];
        }
    }

    /**
     * The centre axes whose sign flips with the player's handedness (lateral ones: the trunk's twist and lateral bend, the root's yaw, roll and sideways
     * shift, the neck's turn and tilt, which carries the sprint's head offset). Pure.
     */
    public static boolean isLateral(String joint, String axis) {
        return switch (joint) {
            case "waist", "neck" -> axis.equals("rotation_right") || axis.equals("lateral_flexion_right");
            case "root" -> axis.equals("yaw") || axis.equals("roll") || axis.equals("shift_x");
            default -> false;
        };
    }

    public final AnimClipDef def;
    public final RigJoints joints;
    private final Entries right, left;

    private ResolvedClip(AnimClipDef def, RigJoints joints, Entries right, Entries left) {
        this.def = def;
        this.joints = joints;
        this.right = right;
        this.left = left;
    }

    /** The entries for an entity of this handedness (main arm left or right). */
    public Entries forHand(boolean leftHanded) {
        return leftHanded ? left : right;
    }

    public static ResolvedClip resolve(AnimClipDef def, RigJoints joints) {
        return new ResolvedClip(def, joints, build(def, joints, false), build(def, joints, true));
    }

    private static Entries build(AnimClipDef def, RigJoints joints, boolean leftHanded) {
        int maskGroups = def.mask().groups();
        int cap = def.channelCount() * 2;
        Entries tmp = new Entries(cap);
        int n = 0;
        for (int c = 0; c < def.channelCount(); c++) {
            RigJoints.Joint joint = joints.joint(def.joint(c));
            RigJoints.Axis axis = joint == null ? null : joint.axis(def.axis(c));
            if (axis == null) {
                LOGGER.warn("[castlelib] anim clip {}: {} {} is not in the joint table; row skipped", def.source(), def.joint(c), def.axis(c));
                continue;
            }
            int sides = AnimGroups.sides(def.side(c), leftHanded);
            for (int bit = AnimGroups.SIDE_RIGHT; bit <= AnimGroups.SIDE_CENTER; bit <<= 1) {
                if ((sides & bit) == 0) continue;
                String side = bit == AnimGroups.SIDE_RIGHT ? RigJoints.RIGHT : bit == AnimGroups.SIDE_LEFT ? RigJoints.LEFT : RigJoints.CENTER;
                int group = AnimGroups.group(def.joint(c), bit, leftHanded);
                if ((group & maskGroups) == 0) continue; // outside the declared mask: the row does not apply
                RigJoints.Channel ch = axis.channel();
                int part = -1, hinge = -1;
                if (!ch.isRoot()) {
                    List<String> parts = joint.parts().get(side);
                    if (parts == null) {
                        LOGGER.warn("[castlelib] anim clip {}: joint {} has no side {}; row skipped", def.source(), joint.id(), side);
                        continue;
                    }
                    for (String name : parts) {
                        part = RigHingeTable.partIndex(name);
                        if (part >= 0) break;
                    }
                    if (part < 0) {
                        LOGGER.warn("[castlelib] anim clip {}: joint {} side {} moves no base part; row skipped", def.source(), joint.id(), side);
                        continue;
                    }
                    if (ch.hinge) {
                        hinge = joints.hingeIndex(RigHingeTable.PARTS[part], joint.id());
                        if (hinge < 0 || hinge >= RigHingeTable.MAX_HINGES) {
                            LOGGER.warn("[castlelib] anim clip {}: part {} has no hinge for {}; row skipped", def.source(), RigHingeTable.PARTS[part], joint.id());
                            continue;
                        }
                    }
                }
                tmp.chan[n] = c;
                tmp.part[n] = part;
                tmp.hinge[n] = hinge;
                tmp.group[n] = group;
                tmp.channel[n] = ch;
                tmp.axis[n] = axis;
                tmp.side[n] = side;
                tmp.angle[n] = !axis.px();
                tmp.flip[n] = leftHanded && def.mirrorCentre() && bit == AnimGroups.SIDE_CENTER && isLateral(def.joint(c), def.axis(c));
                tmp.add[n] = def.addsJoint(def.joint(c));
                tmp.chest[n] = "waist".equals(joint.id()) && "rotation_right".equals(axis.id());
                n++;
            }
        }
        Entries out = new Entries(n);
        System.arraycopy(tmp.chan, 0, out.chan, 0, n);
        System.arraycopy(tmp.part, 0, out.part, 0, n);
        System.arraycopy(tmp.hinge, 0, out.hinge, 0, n);
        System.arraycopy(tmp.group, 0, out.group, 0, n);
        System.arraycopy(tmp.channel, 0, out.channel, 0, n);
        System.arraycopy(tmp.axis, 0, out.axis, 0, n);
        System.arraycopy(tmp.side, 0, out.side, 0, n);
        System.arraycopy(tmp.angle, 0, out.angle, 0, n);
        System.arraycopy(tmp.flip, 0, out.flip, 0, n);
        System.arraycopy(tmp.add, 0, out.add, 0, n);
        System.arraycopy(tmp.chest, 0, out.chest, 0, n);
        for (int i = 0; i < n && !out.turns; i++) out.turns = out.chest[i] || AnimRootWrite.rootTurn(out.channel[i]);
        return out;
    }
}
