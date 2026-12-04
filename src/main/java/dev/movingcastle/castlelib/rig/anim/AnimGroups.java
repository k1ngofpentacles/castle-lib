package dev.movingcastle.castlelib.rig.anim;

/**
 * Animation batch 0 part B: which concrete sides and joint groups a clip channel moves for one entity (its handedness is
 * known at play start). Pure. Lane call (part A left it open): {@code right} / {@code left} on an arm joint become the main
 * or the off arm by handedness, {@code both} is both arms; {@code main} / {@code lead} are the main side, {@code off} /
 * {@code trail} the other (lead and trail are the main side's leg and the other until batch 1's walk phase).
 *
 * <p>Unfrozen before Castle Lib animation 1.0: names may change.
 */
public final class AnimGroups {
    /** Bits of {@link #sides}: the concrete model sides a channel writes. */
    public static final int SIDE_RIGHT = 1, SIDE_LEFT = 2, SIDE_CENTER = 4;

    private AnimGroups() {
    }

    /** The concrete sides ({@code SIDE_*} bits) of a channel with {@link AnimSide} code {@code sideCode}. */
    public static int sides(int sideCode, boolean leftHanded) {
        switch (sideCode) {
            case AnimSide.RIGHT:
                return SIDE_RIGHT;
            case AnimSide.LEFT:
                return SIDE_LEFT;
            case AnimSide.BOTH:
                return SIDE_RIGHT | SIDE_LEFT;
            case AnimSide.MAIN:
            case AnimSide.LEAD:
                return leftHanded ? SIDE_LEFT : SIDE_RIGHT;
            case AnimSide.OFF:
            case AnimSide.TRAIL:
                return leftHanded ? SIDE_RIGHT : SIDE_LEFT;
            default:
                return SIDE_CENTER;
        }
    }

    /** The group bit one concrete side ({@code SIDE_RIGHT}, {@code SIDE_LEFT} or {@code SIDE_CENTER}) of {@code joint} moves. */
    public static int group(String joint, int concreteSide, boolean leftHanded) {
        int code = AnimSide.CENTER;
        if (concreteSide == SIDE_RIGHT) code = leftHanded ? AnimSide.OFF : AnimSide.MAIN;
        else if (concreteSide == SIDE_LEFT) code = leftHanded ? AnimSide.MAIN : AnimSide.OFF;
        return AnimMask.groupOf(joint, code);
    }

    /**
     * The groups the clip claims for an entity of this handedness: every row's resolved groups, filtered by the clip's
     * declared mask (rows outside the mask do not apply, so they claim nothing).
     */
    public static int claimed(AnimClipDef def, boolean leftHanded) {
        int mask = def.mask().groups();
        int all = 0;
        for (int c = 0; c < def.channelCount(); c++) {
            int s = sides(def.side(c), leftHanded);
            for (int bit = 1; bit <= SIDE_CENTER; bit <<= 1) {
                if ((s & bit) != 0) all |= group(def.joint(c), bit, leftHanded) & mask;
            }
        }
        return all;
    }
}
