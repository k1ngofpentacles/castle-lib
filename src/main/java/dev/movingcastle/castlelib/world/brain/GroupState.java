package dev.movingcastle.castlelib.world.brain;

/**
 * What a herd is doing. The byte code is a field and is the only thing ever saved or sent: never {@code ordinal()}, so the
 * order of the constants can change and the codes cannot (far-fauna council, point 4). Phase 1 uses only {@link #FLEEING}.
 */
public enum GroupState {
    GRAZING(0), TRAVELLING(1), BUNCHED(2), FLEEING(3), HUNTED(4), RESTING(5);

    private final byte code;

    GroupState(int code) {
        this.code = (byte) code;
    }

    public byte code() {
        return code;
    }

    /** The state with this code; {@link #GRAZING} for an unknown code (a newer save). */
    public static GroupState fromCode(byte code) {
        for (GroupState s : values()) {
            if (s.code == code) {
                return s;
            }
        }
        return GRAZING;
    }
}
