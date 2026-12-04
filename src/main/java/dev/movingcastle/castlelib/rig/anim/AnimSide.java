package dev.movingcastle.castlelib.rig.anim;

/**
 * Side codes of a clip channel (animation batch 0, part A). Pure. {@code main} / {@code off} are resolved to right or
 * left from the entity's handedness when the clip is applied; {@code lead} / {@code trail} (legs only) from the walk
 * phase when batch 1 draws a walk. Until then {@code lead} = the main side's leg (LANE, design castle-lib-anim-batch0
 * section 1).
 */
public final class AnimSide {
    public static final int CENTER = 0, RIGHT = 1, LEFT = 2, BOTH = 3, MAIN = 4, OFF = 5, LEAD = 6, TRAIL = 7;
    private static final String[] NAMES = {"center", "right", "left", "both", "main", "off", "lead", "trail"};

    private AnimSide() {
    }

    /** The code of a side name, or -1 when it is not one of the eight. */
    public static int code(String name) {
        for (int i = 0; i < NAMES.length; i++) {
            if (NAMES[i].equals(name)) return i;
        }
        return -1;
    }

    public static String name(int code) {
        return NAMES[code];
    }
}
