package dev.movingcastle.castlelib.combat.posture;

import java.util.List;

import dev.movingcastle.castlelib.combat.moveset.Moveset;

/**
 * The pure timing rules of a chain, shared by the server ({@link PostureTracker}) and the attacker's own client (which predicts the
 * same ticks from the same table), so both read one rule (combat slice 1b; design docs/design/combat-slice-sword-mace.md 3.3, 3.4;
 * every number is data in the moveset, {@code PROVISIONAL(combat-slice)}). No state, no entity.
 */
public final class PostureChain {
    private PostureChain() {
    }

    /** The name of the blow a click with no movement throws from {@code from}, or null when the moveset names none. */
    public static String noMovementBlow(Moveset.Postures data, Posture from) {
        return data.noMovement().get(from);
    }

    /**
     * The name of the blow a click with {@code move} throws from {@code from} (design 3.2): a lunge the lunge (else the thrust), forward
     * the thrust, back the withdrawing cut, left and right the side cut of that side; a weapon whose table has no such blow (the mace has
     * no thrust and no lunge) gives its no-movement blow, "its natural next cut". Null when the table names none for this posture.
     */
    public static String blowFor(Moveset.Postures data, Posture from, StrikeMovement.Move move) {
        String[] names = switch (move) {
            case LUNGE -> new String[]{"lunge", "thrust"};
            case FORWARD -> new String[]{"thrust"};
            case BACK -> new String[]{"withdrawing"};
            case LEFT -> new String[]{"side_left"};
            case RIGHT -> new String[]{"side_right"};
            case STANDING -> new String[0];
        };
        for (String n : names) {
            if (data.blows().containsKey(n)) {
                return n;
            }
        }
        return noMovementBlow(data, from);
    }

    /** The extra reach of {@code blowName} on the landing's reach check: the moveset's lunge reach for the lunge, else 0. */
    public static double reachOf(Moveset.Postures data, String blowName) {
        return "lunge".equals(blowName) ? data.lungeReach() : 0.0;
    }

    /** Ticks to hit of {@code blow} thrown from {@code from}: the carry time from the carry (when the blow has one), else the raised time. */
    public static int ticks(Moveset.Blow blow, Posture from) {
        return from == Posture.CARRY && blow.carry() > 0 ? blow.carry() : blow.raised();
    }

    /**
     * Ticks after contact when a buffered blow may be thrown: the moveset's {@code chain_after} when it has one (the sword), else the
     * mace's arc by blow (decisions.md:1064): a listed [last blow, next blow] pair reverses, every other pair continues; else the
     * recovery.
     */
    public static int chainTicks(Moveset.Postures data, String lastBlow, String nextBlow) {
        if (data.chainAfter() >= 0) {
            return data.chainAfter();
        }
        if (data.arc().isPresent()) {
            Moveset.Arc arc = data.arc().get();
            for (List<String> pair : arc.reverses()) {
                if (pair.size() == 2 && pair.get(0).equals(lastBlow) && pair.get(1).equals(nextBlow)) {
                    return arc.reverseTicks();
                }
            }
            return arc.continueTicks();
        }
        return data.recoverAfter();
    }

    /**
     * The tick a click made at {@code click} starts its blow when the last blow's contact is {@code contact} (already past or still
     * ahead): a click up to the chain tick (contact + {@link #chainTicks}) is thrown at the chain tick; a click after it but before
     * the recovery ends (contact + {@code recover_after}) is a fresh blow and waits for the recovery; a click at or after the end
     * of the recovery starts at once. The first of the last two is the 1b reading of "a fresh blow needs recoverUntil" (notes 1b, Q1).
     */
    public static long startAt(Moveset.Postures data, long click, long contact, String lastBlow, String nextBlow) {
        long chain = contact + chainTicks(data, lastBlow, nextBlow);
        long recover = contact + data.recoverAfter();
        if (click >= recover) {
            return click;
        }
        return click <= chain ? chain : recover;
    }
}
