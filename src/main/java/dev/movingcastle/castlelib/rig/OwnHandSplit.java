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
     * Fills {@code {@code vanilla[0]} (main) and {@code vanilla[1]} (off).
     *
     * @param mainMap     the main hand holds a map
     * @param offMap      the off hand holds a map
     * @param offEmpty    the off hand is empty (a main-hand map is then held in two hands)
     * @param usingHand   the hand in use, 0 or 1, or -1 when no item is in use
     * @param eatsOrDrinks the item in use has the eat or drink animation
     * @param scoping     the item in use is a spyglass being looked through
     * @param takenMain   a mod took the main hand over the last time it was drawn
     * @param takenOff    the same for the off hand
     */
    public static void decide(boolean[] vanilla, boolean mainMap, boolean offMap, boolean offEmpty, int usingHand, boolean eatsOrDrinks, boolean scoping,
                              boolean takenMain, boolean takenOff) {
        boolean twoHandedMap = mainMap && offEmpty;
        vanilla[0] = takenMain || mainMap || twoHandedMap;
        vanilla[1] = takenOff || offMap || twoHandedMap;
        if (usingHand >= 0 && usingHand <= 1 && (eatsOrDrinks || scoping)) vanilla[usingHand] = true;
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
