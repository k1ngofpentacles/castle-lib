package dev.movingcastle.castlelib.combat.posture;

import javax.annotation.Nullable;

/**
 * How a posture blow rides the {@code castlelib:strike} signal argument to the clients that draw it (combat slice part 2). The argument
 * is one byte ({@code AnimSignalNet}); the variant and side use bits 0..3 ({@code StrikeVariant}), so the blow takes the top four:
 * <pre>
 *   bit 7      1 = this strike is a posture blow (bits 4..6 name it)
 *   bits 4..6  the blow id, the index in {@link #NAMES}
 *   bits 0..3  variant | side &lt;&lt; 3, unchanged
 * </pre>
 * A strike with bit 7 clear (every other weapon, the falling blow, the mace smash, a click the table names no blow for) is read as before.
 * The start posture is not in the argument: a watcher knows it from the {@code castlelib:posture} hold it already received, and the
 * end posture and the recovery length come from the posture table every client has (the strike table payload). Pure.
 */
public final class PostureBlows {
    /** The blow names of the moveset tables, in id order. Never reordered: the id is on the wire. */
    public static final String[] NAMES = {"descending", "rising", "from_point", "thrust", "lunge", "side_left", "side_right", "withdrawing"};
    public static final int FLAG = 0x80;
    public static final int SHIFT = 4;
    private static final int MASK = 0x70;

    private PostureBlows() {
    }

    /** The id of a blow name, or -1. */
    public static int idOf(@Nullable String name) {
        if (name != null) {
            for (int i = 0; i < NAMES.length; i++) {
                if (NAMES[i].equals(name)) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** {@code arg} with the blow written into it; {@code arg} unchanged when the name has no id. */
    public static int encode(int arg, @Nullable String blow) {
        int id = idOf(blow);
        return id < 0 ? arg : (arg & 0x0F) | FLAG | (id << SHIFT);
    }

    public static boolean has(int arg) {
        return (arg & FLAG) != 0;
    }

    /** The blow name of an argument, or null when bit 7 is clear. */
    @Nullable
    public static String blowOf(int arg) {
        return has(arg) ? NAMES[(arg & MASK) >> SHIFT] : null;
    }
}
