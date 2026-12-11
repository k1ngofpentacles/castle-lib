package dev.movingcastle.castlelib.rig.anim;

import java.util.Locale;

/**
 * The frozen clip masks and the joint groups they cover (animation batch 0, part A; design castle-lib-animation-api
 * "The masks"). Pure. A mask is a bit set over six groups: head, trunk (the waist chain), main arm, off arm, legs, root.
 * The split is at the waist, not the hip.
 */
public enum AnimMask {
    HEAD("head", AnimMask.G_HEAD),
    TRUNK("trunk", AnimMask.G_TRUNK),
    MAIN_ARM("main_arm", AnimMask.G_MAIN_ARM),
    OFF_ARM("off_arm", AnimMask.G_OFF_ARM),
    ARMS("arms", AnimMask.G_MAIN_ARM | AnimMask.G_OFF_ARM),
    LEGS("legs", AnimMask.G_LEGS),
    ROOT("root", AnimMask.G_ROOT),
    UPPER("upper", AnimMask.G_TRUNK | AnimMask.G_MAIN_ARM | AnimMask.G_OFF_ARM),
    LOWER("lower", AnimMask.G_LEGS | AnimMask.G_ROOT),
    ALL("all", AnimMask.G_HEAD | AnimMask.G_TRUNK | AnimMask.G_MAIN_ARM | AnimMask.G_OFF_ARM | AnimMask.G_LEGS | AnimMask.G_ROOT);

    public static final int G_HEAD = 1, G_TRUNK = 2, G_MAIN_ARM = 4, G_OFF_ARM = 8, G_LEGS = 16, G_ROOT = 32;

    public final String id;
    private final int groups;

    AnimMask(String id, int groups) {
        this.id = id;
        this.groups = groups;
    }

    /** The groups this mask covers, as a bit set of the {@code G_*} constants. */
    public int groups() {
        return groups;
    }

    /** The mask named {@code id}, or null. */
    public static AnimMask of(String id) {
        if (id == null) return null;
        String s = id.toLowerCase(Locale.ROOT);
        for (AnimMask m : values()) {
            if (m.id.equals(s)) return m;
        }
        return null;
    }

    /**
     * The groups a row on {@code joint} with side {@code sideCode} ({@link AnimSide}) moves, as a bit set; 0 for a joint
     * that is not in the table's frozen list. {@code neck} = head, {@code waist} = trunk, shoulder / elbow / forearm /
     * wrist by side ({@code main} = the main arm, {@code off} = the off arm), hip / knee / ankle = legs, {@code root} =
     * root. {@code right}, {@code left} and {@code both} on an arm joint cannot be told apart from main and off before the
     * entity's handedness is known (at apply time), so they count as BOTH arms here: a clip with a right-arm row claims
     * both arms in a layer's cut-out (a conservative claim).
     */
    public static int groupOf(String joint, int sideCode) {
        if (joint == null) return 0;
        switch (joint) {
            case "neck":
                return G_HEAD;
            case "waist":
                return G_TRUNK;
            case "shoulder":
            case "elbow":
            case "forearm":
            case "wrist":
            case "hand": // hand-grip-axis: the hand turns with the arm
                if (sideCode == AnimSide.MAIN) return G_MAIN_ARM;
                if (sideCode == AnimSide.OFF) return G_OFF_ARM;
                return G_MAIN_ARM | G_OFF_ARM;
            case "hip":
            case "knee":
            case "ankle":
                return G_LEGS;
            case "root":
                return G_ROOT;
            default:
                return 0;
        }
    }
}
