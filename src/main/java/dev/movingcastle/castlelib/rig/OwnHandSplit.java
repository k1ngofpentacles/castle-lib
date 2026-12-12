package dev.movingcastle.castlelib.rig;

import java.util.HashSet;
import java.util.Set;

/**
 * One-pass own body, part 2 (brief castle-lib-one-pass, PROVISIONAL(one-pass-own-body)): which hands the body draws in the world pass and which hands
 * stay with the hand pass. Pure (no client classes; the dedicated test server loads it).
 *
 * <p>A hand is VANILLA when the screen-space hand pass keeps drawing it: (a) USER card 2026-12-11 "Vanilla's screen hand for map, food and spyglass
 * (Recommended)": the map (two-handed: both arms), eating and drinking, and the spyglass in use; (b) a hand some mod takes over by cancelling
 * {@code RenderHandEvent} (Thaumaturge's wand and thaumometer, our Thaumic Bases and Concilium renderers, create_thaumaturgy, Alex's Mobs ...), learned
 * from the event itself ({@link Memory}). For a vanilla hand the body hides that arm and that item; for every other hand the hand pass is cancelled and
 * the body draws it. Index 0 is the main hand, 1 the off hand.
 */
public final class OwnHandSplit {
    private OwnHandSplit() {
    }

    /**
     * What {@link #decide} reads (part 2b: the item facts are those of {@code ItemInHandRenderer}'s CACHED stacks, the ones the hand pass, vanilla and the
     * takeover mods draw, which lag the player's real hands by about 3 ticks on a swap; {@code using}, {@code eatsOrDrinks} and {@code scoping} are the
     * player's). Defaults: nothing held, both hands rendered by vanilla.
     */
    public static final class In {
        public boolean mainMap, offMap, mainEmpty, offEmpty;
        /** The hand in use, 0 or 1, or -1 when no item is in use. */
        public int using = -1;
        public boolean eatsOrDrinks, scoping;
        /** A mod took the main / off hand over the last time that hand and item were drawn. */
        public boolean takenMain, takenOff;
        /** Vanilla's {@code evaluateWhichHandsToRender}: does the hand pass call that hand at all this frame (see {@link #handsRendered}). */
        public boolean rendersMain = true, rendersOff = true;
    }

    /**
     * Fills {@code vanilla[0]} (main) and {@code vanilla[1]} (off): true = the hand pass draws that hand, so the body hides its arm and item.
     *
     * <p>Part 2b item 1: a takeover of one hand while the OTHER hand is empty marks both hands (the takeover draws both arms from its one event, as vanilla's
     * two-handed map does: Thaumaturge's thaumometer, Concilium's monitor and drum; the off-hand drum with an empty main hand the other way round).
     * Item 3: a hand is never left vanilla when vanilla will not draw it this frame: vanilla draws an EMPTY hand only for the main hand, and skips a hand the
     * selection leaves out (a bow drawn, a charged crossbow); such a hand is drawn by the body unless the other hand's two-handed draw covers it.
     * The spyglass in use is the one exception (vanilla's scope overlay is the picture; the arm stays hidden on the body).
     */
    public static void decide(boolean[] vanilla, In in) {
        boolean mainTwo = in.offEmpty && (in.mainMap || in.takenMain); // the main event draws both arms
        boolean offTwo = in.mainEmpty && in.takenOff; // the off event draws both arms (the off-hand drum, empty main hand)
        boolean main = in.takenMain || in.mainMap || mainTwo || offTwo;
        boolean off = in.takenOff || in.offMap || mainTwo || offTwo;
        boolean mainDrawn = in.rendersMain || (offTwo && in.rendersOff);
        boolean offDrawn = (in.rendersOff && !in.offEmpty) || (mainTwo && in.rendersMain);
        boolean usingVanilla = in.using >= 0 && in.using <= 1 && (in.eatsOrDrinks || in.scoping);
        vanilla[0] = (main || (usingVanilla && in.using == 0)) && (mainDrawn || (in.scoping && in.using == 0));
        vanilla[1] = (off || (usingVanilla && in.using == 1)) && (offDrawn || (in.scoping && in.using == 1));
    }

    /**
     * Vanilla's {@code ItemInHandRenderer.evaluateWhichHandsToRender} (:352-378) as a pure function: bit 0 = the main hand is drawn, bit 1 = the off hand.
     *
     * @param bowOrCrossbowHeld any of the two hands holds a bow or a crossbow
     * @param using             the player is using an item
     * @param useItemBowLike    the item in use is a bow or a crossbow
     * @param usedHand          the hand in use, 0 or 1
     * @param mainCharged       the main hand holds a charged crossbow
     * @param offCharged        the off hand holds a charged crossbow
     */
    public static int handsRendered(boolean bowOrCrossbowHeld, boolean using, boolean useItemBowLike, int usedHand, boolean mainCharged, boolean offCharged) {
        if (!bowOrCrossbowHeld) return 3;
        if (using) {
            if (!useItemBowLike) return usedHand == 0 && offCharged ? 1 : 3;
            return usedHand == 0 ? 1 : 2;
        }
        return mainCharged ? 1 : 3;
    }

    /** The two arm flags of a humanoid model from the split: {@code out[0]} right, {@code out[1]} left (the main arm is the right one for a right-hander). */
    public static void armsHidden(boolean[] vanilla, boolean rightIsMain, boolean[] out) {
        out[0] = vanilla[rightIsMain ? 0 : 1];
        out[1] = vanilla[rightIsMain ? 1 : 0];
    }

    /** The hand pass's gate for one hand: cancelled (the body draws it) only when the world pass drew the body this frame and the hand is not a vanilla one. */
    public static boolean cancelsHandPass(boolean worldDrew, boolean vanillaHand) {
        return worldDrew && !vanillaHand;
    }

    /**
     * What the last {@code RenderHandEvent} said about each (hand, key) pair, key being the item in that hand (the empty hand is a key of its own). The
     * event runs in the hand pass, AFTER the world pass drew the body, so the body can only be told what the last frame's event said: an item seen taken over
     * is hidden on the body from then on (the first frame of a new takeover shows both: not avoidable without drawing the hand pass first); an item seen
     * NOT taken over is a body item again. A hand pass call that is not cancelled draws the vanilla hand for a hand the memory still says is taken, so
     * nothing is ever left with no arm. A mod's state-dependent takeover (a mill grinding) flips one frame late.
     */
    public static final class Memory<K> {
        private final Set<K> taken0 = new HashSet<>(), taken1 = new HashSet<>();

        public void record(int hand, K key, boolean cancelled) {
            Set<K> s = hand == 0 ? taken0 : taken1;
            if (cancelled) s.add(key);
            else s.remove(key);
        }

        public boolean taken(int hand, K key) {
            return (hand == 0 ? taken0 : taken1).contains(key);
        }

        public void clear() {
            taken0.clear();
            taken1.clear();
        }
    }
}
