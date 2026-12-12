package dev.movingcastle.castlelib.combat.dodge;

/**
 * DECIDED(backstep-yield-fresh-input, combat executive 2026-12-12): THE one place that says when the backstep yields to the player after its feet-down marker
 * ({@code RollDrive} feeds a {@link Tracker} every client tick while a backstep plays, drive or watch). Pure, so a test needs no client.
 *
 * <p>The rule (option (a)): from the marker's whole tick ({@code yieldFrom}) the backstep yields to a JUMP, and to movement input that is not the press's own: a key (or a stick
 * direction) that was not held continuously since the press. So the keys held at the press and still held ("keep stepping back") never yield: the drive and the clip run on to the
 * last tick. A different direction pressed (A or D while S stays held), and a key released and pressed again after the marker (the same direction included), yield. A blow, another
 * dodge and a use are the callers' own checks ({@code RollHandsClient}, the gate).
 *
 * <p>The press keys are the keys held at the first driven tick (the tick after the press); until the marker they are the baseline whatever is pressed or released (the drive zeroes
 * the input then), from the marker on the held set is ANDed with each tick's input, so a release drops the key from it for good.
 */
public final class BackstepYield {
    /** The input bits: the signs of the forward and left impulses (the keys' movement) and the jump. */
    public static final int UP = 1, DOWN = 2, LEFT = 4, RIGHT = 8, JUMP = 16, MOVE = 15;
    /**
     * The impulse beyond which a movement axis counts as pressed: the threshold the dodge direction itself uses ({@code DodgeClient.tryDodge}: a direction whose length is under
     * 1.0E-4 is "none held", the backstep with no key). A stick's own dead zone is the controller layer's (it delivers 0 inside it); there is no second dead zone here. PROVISIONAL(backstep-yield-controller): the yield with a controller stick (a drifting stick, a stick held since the press) is not tested.
     */
    public static final float IMPULSE_EPS = 1.0E-4F;

    private BackstepYield() {
    }

    /** The input bits of this tick's movement input (forward and left impulses beyond {@link #IMPULSE_EPS} by sign, the jump). */
    public static int mask(float forwardImpulse, float leftImpulse, boolean jumping) {
        int m = 0;
        if (forwardImpulse > IMPULSE_EPS) m |= UP;
        else if (forwardImpulse < -IMPULSE_EPS) m |= DOWN;
        if (leftImpulse > IMPULSE_EPS) m |= LEFT;
        else if (leftImpulse < -IMPULSE_EPS) m |= RIGHT;
        if (jumping) m |= JUMP;
        return m;
    }

    /** Whether a blow (an attack click) at driven tick {@code k} yields a backstep with first yield tick {@code yieldFrom} that is driven or watched. Never for a roll ({@code MAX_VALUE}). */
    public static boolean blowYields(boolean driven, int k, int yieldFrom) {
        return driven && yieldFrom != Integer.MAX_VALUE && k >= yieldFrom;
    }

    /** One backstep's yield state. {@code yieldFrom} is {@link Integer#MAX_VALUE} for a roll, which never yields. */
    public static final class Tracker {
        private final int yieldFrom;
        private int pressKeys;
        private int held;

        public Tracker(int yieldFrom) {
            this.yieldFrom = yieldFrom;
        }

        /**
         * One client tick: {@code k} the driven tick (1 = the first after the press), {@code input} the raw {@link #mask} bits. Returns whether the backstep yields now. The first
         * driven tick fixes the press keys; before {@code yieldFrom} nothing yields and the held set is the press keys.
         */
        public boolean step(int k, int input) {
            if (yieldFrom == Integer.MAX_VALUE) {
                return false;
            }
            if (k <= 1) {
                pressKeys = input & MOVE;
                held = pressKeys;
            }
            if (k < yieldFrom) {
                return false;
            }
            held &= input;
            return (input & ~held) != 0;
        }

        /** Whether tick {@code k} is at or after the first tick that may yield (a blow's own check). */
        public boolean open(int k) {
            return yieldFrom != Integer.MAX_VALUE && k >= yieldFrom;
        }

        /** The keys held at the press, as the rule sees them (tests). */
        public int pressKeys() {
            return pressKeys;
        }
    }
}
