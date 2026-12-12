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
 * from the item itself ({@link Kind}, DECIDED before the body draws, part 4 item 7) and, for a mod this class does not know, from the event of the last
 * frame ({@link Memory}). For a vanilla hand the body hides that arm and that item; for every other hand the hand pass is cancelled and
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
        /**
         * What the takeover of the main / off hand's event draws this frame (part 4 item 7): 0 = nobody took that hand over, 1 = the takeover draws that
         * hand's own arm (the arm of the hand it takes, EMPTY OR NOT: a wand, a bracelet's cast, a mill), 2 = it draws both arms from the one event (the
         * thaumometer, the monitor and the drum with the other hand empty). See {@link #takeover} for the known items and {@link Memory} for the rest.
         */
        public int takeMain, takeOff;
        /** Vanilla's {@code evaluateWhichHandsToRender}: does the hand pass call that hand at all this frame (see {@link #handsRendered}). */
        public boolean rendersMain = true, rendersOff = true;
    }

    /**
     * Fills {@code vanilla[0]} (main) and {@code vanilla[1]} (off): true = the hand pass draws that hand, so the body hides its arm and item.
     *
     * <p>Part 4 item 7: the body hides exactly the arms the takeovers draw THIS frame ({@code takeMain}, {@code takeOff}: a takeover draws only when vanilla
     * calls its hand, as no event fires otherwise), plus vanilla's own: the map (two-handed with the other hand empty), eating, drinking and the spyglass.
     * A hand nobody draws stays on the body: a wand in the main hand with an empty off hand leaves the off arm to the body (the wand draws its own hand
     * only), while an empty off hand a mod takes over (a bracelet's cast, the mill) is that mod's arm, so the body hides it. Part 2b item 3: vanilla's
     * own hand is never left vanilla when vanilla will not draw it this frame (vanilla draws an EMPTY hand only for the main hand, and skips a hand the
     * selection leaves out: a bow drawn, a charged crossbow); such a hand is drawn by the body unless the other hand's two-handed draw covers it. The
     * spyglass in use is the one exception (vanilla's scope overlay is the picture; the arm stays hidden on the body).
     */
    public static void decide(boolean[] vanilla, In in) {
        boolean tm = in.takeMain != 0 && in.rendersMain, to = in.takeOff != 0 && in.rendersOff; // the takeover's event fires only for a hand vanilla calls
        boolean takesMain = tm || (to && in.takeOff == 2);
        boolean takesOff = to || (tm && in.takeMain == 2);
        boolean mapTwo = in.offEmpty && in.mainMap; // vanilla's two-handed map: the main event draws both arms
        boolean main = in.mainMap || mapTwo;
        boolean off = in.offMap || mapTwo;
        boolean mainDrawn = in.rendersMain;
        boolean offDrawn = (in.rendersOff && !in.offEmpty) || (mapTwo && in.rendersMain);
        boolean usingVanilla = in.using >= 0 && in.using <= 1 && (in.eatsOrDrinks || in.scoping);
        vanilla[0] = takesMain || ((main || (usingVanilla && in.using == 0)) && (mainDrawn || (in.scoping && in.using == 0)));
        vanilla[1] = takesOff || ((off || (usingVanilla && in.using == 1)) && (offDrawn || (in.scoping && in.using == 1)));
    }

    /**
     * The takeovers this class knows by the item in the hand (part 4 item 7): what each draws is read from the mod's own {@code RenderHandEvent} handler
     * (Thaumaturge 1.1.1 {@code WandHandRenderer} and {@code ThaumometerHandRenderer}, read from the jar; Thaumic Concilium's {@code FirstPersonHands}).
     */
    public enum Kind {
        /** No takeover known for the item. */
        NONE,
        /** Cancels its hand's event and draws that hand's own arm only: any {@code ItemWand} (Thaumaturge's wand, Thaumic Bases' casting bracelet). */
        ONE,
        /** Thaumaturge's thaumometer: both arms from the main hand's event when the off hand is empty, else its own hand's arm. */
        THAUMOMETER,
        /** Thaumic Concilium's Astral Monitor: both arms from the main hand's event when the off hand is empty; not taken in the off hand. */
        MONITOR,
        /** Thaumic Concilium's drum: as the monitor in the main hand; in the off hand (the stance) both arms when played or the main hand is empty, else its own arm. */
        DRUM
    }

    /** The item classes of the known takeovers (the item's own class or a superclass of it), by name: the classes of other mods are not on this module's path. */
    public static Kind kindForClassName(String className) {
        return switch (className) {
            case "com.leclowndu93150.thaumaturge.content.wands.ItemWand" -> Kind.ONE;
            case "com.leclowndu93150.thaumaturge.content.item.ThaumometerItem" -> Kind.THAUMOMETER;
            case "dev.movingcastle.thaumicconcilium.item.AstralMonitor" -> Kind.MONITOR;
            case "dev.movingcastle.thaumicconcilium.item.ThaumaturgeDrum" -> Kind.DRUM;
            default -> Kind.NONE;
        };
    }

    private static final ClassValue<Kind> KIND = new ClassValue<>() {
        @Override
        protected Kind computeValue(Class<?> type) {
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                Kind k = kindForClassName(c.getName());
                if (k != Kind.NONE) return k;
            }
            return Kind.NONE;
        }
    };
    private static final ClassValue<Boolean> BRACELET = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                if (c.getName().equals("dev.movingcastle.thaumicbases.api.bracelet.CastingBracelet")) return Boolean.TRUE;
            }
            return Boolean.FALSE;
        }
    };

    /** The known takeover of an item of this class (its own class or the nearest superclass named in {@link #kindForClassName}); cached per class. */
    public static Kind kindOfClass(Class<?> itemClass) {
        return KIND.get(itemClass);
    }

    /** True for Thaumic Bases' casting bracelet (by class name): the main-hand item Concilium's drum stance allows. Cached per class. */
    public static boolean isBraceletClass(Class<?> itemClass) {
        return BRACELET.get(itemClass);
    }

    /**
     * What the takeover of an item of {@code kind} draws when it sits in the {@code mainHand} (else the off hand): 0 none, 1 its own arm, 2 both arms. Pure.
     * {@code otherHandEmpty}: the player's OTHER hand is empty now (the mods read it live). {@code drumStance}: an off-hand drum with the main hand empty or
     * holding a bracelet (Concilium's stance); {@code drumBothArms}: in that stance the drum is played, or the main hand is empty (the off event draws the
     * striking main arm; a bracelet in the main hand that is not played is left to the bracelet's own takeover).
     */
    public static int takeover(Kind kind, boolean mainHand, boolean otherHandEmpty, boolean drumStance, boolean drumBothArms) {
        return switch (kind) {
            case NONE -> 0;
            case ONE -> 1;
            case THAUMOMETER -> mainHand && otherHandEmpty ? 2 : 1;
            case MONITOR -> mainHand && otherHandEmpty ? 2 : 0;
            case DRUM -> mainHand ? (otherHandEmpty ? 2 : 0) : (drumStance ? (drumBothArms ? 2 : 1) : 0);
        };
    }

    /** The memory's answer for an item no known takeover covers: a takeover remembered for that hand and item is assumed one-handed (it draws its own hand's arm, empty or not). */
    public static int fromMemory(boolean taken) {
        return taken ? 1 : 0;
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
     * event runs in the hand pass, AFTER the world pass drew the body, so for a mod the known kinds ({@link Kind}) do not cover the body can only be told
     * what the last frame's event said: an item seen taken over is hidden on the body from then on (the first frame of such a takeover shows both arms; the
     * known kinds do not have that frame); an item seen NOT taken over is a body item again. A hand pass call that is not cancelled draws the vanilla hand
     * for a hand the memory still says is taken, so nothing is ever left with no arm. A mod's state-dependent takeover (a mill grinding, a bracelet's
     * cast) flips one frame late, and is assumed one-handed ({@link #fromMemory}).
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
