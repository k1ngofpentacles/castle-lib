package dev.movingcastle.castlelib.combat.posture;

import dev.movingcastle.castlelib.combat.moveset.Moveset;

/**
 * The attacker's own client's prediction of its posture blows (combat slice 1b), pure so it tests headless. It reads the same table
 * the server sent ({@code Moveset.Postures}) through the same rules ({@link PostureChain}) as {@link PostureTracker}, so the pending
 * window and the local clip start use the ticks the server will use: from the posture the {@code castlelib:posture} signal last
 * carried for a fresh blow, and from the end of the blow before for a chained one. Client thread only; nothing here is saved.
 *
 * <p>One current blow (started, loading, then recovering), at most one stored click, and the last posture signal. A click made while
 * the blow is loading or recovering is stored and started at {@link PostureChain#startAt}; the caller starts it then ({@link #fire}).
 */
public final class PostureLocal {
    /** What a click does: start now, be stored for {@link Step#startAt()}, or be dropped (the blow before it was cancelled and still holds its time). */
    public enum Kind { NONE, START, BUFFER, DROP }

    /** One decided blow: its table name, where it starts from and ends, ticks to hit and the tick it starts. */
    public record Step(Kind kind, String blow, Posture from, Posture end, int ticks, long startAt) {
        static final Step NONE = new Step(Kind.NONE, null, Posture.CARRY, Posture.CARRY, 0, 0L);
        static final Step DROP = new Step(Kind.DROP, null, Posture.CARRY, Posture.CARRY, 0, 0L);
    }

    private Posture signal = Posture.CARRY;
    private Moveset.Postures data;
    private String blow;
    private Posture blowEnd = Posture.CARRY;
    private long due = Long.MIN_VALUE;
    private boolean cancelled;
    private boolean has;
    private boolean stored;
    private long storedAt;
    private StrikeMovement.Move storedMove = StrikeMovement.Move.STANDING;
    private long begunAt = Long.MIN_VALUE;

    /** The posture the server last announced for this player. */
    public void signal(Posture posture) {
        this.signal = posture;
    }

    public Posture signal() {
        return signal;
    }

    /** What a click on a living target does at {@code now} for a weapon with {@code postures}. Pure: nothing is recorded until {@link #begin}. */
    public Step click(Moveset.Postures postures, long now) {
        return click(postures, now, StrikeMovement.Move.STANDING);
    }

    /** {@link #click(Moveset.Postures, long)} for a click with {@code move}, the movement as the client claims it (combat slice 1c). */
    public Step click(Moveset.Postures postures, long now, StrikeMovement.Move move) {
        if (has && data != postures) {
            forget();
        }
        Posture from;
        long contact;
        String last;
        if (has && cancelled && now < due) {
            return Step.DROP; // the server keeps a cancelled blow queued until it would have landed: it refuses a click until then
        }
        if (has && !cancelled && now < due + postures.recoverAfter()) {
            from = blowEnd;
            contact = due;
            last = blow;
        } else {
            return fresh(postures, signal, now, move);
        }
        String next = PostureChain.blowFor(postures, from, move);
        Moveset.Blow nb = next == null ? null : postures.blows().get(next);
        if (nb == null) {
            return Step.NONE;
        }
        long startAt = PostureChain.startAt(postures, now, contact, last, next);
        if (startAt <= now) {
            return fresh(postures, from, now, move);
        }
        return new Step(Kind.BUFFER, next, from, nb.ends(), PostureChain.ticks(nb, from), startAt);
    }

    private static Step fresh(Moveset.Postures postures, Posture from, long now, StrikeMovement.Move move) {
        String name = PostureChain.blowFor(postures, from, move);
        Moveset.Blow b = name == null ? null : postures.blows().get(name);
        return b == null ? Step.NONE : new Step(Kind.START, name, from, b.ends(), PostureChain.ticks(b, from), now);
    }

    /** The blow of {@code step} starts at {@code step.startAt()} (or at {@code at}, for a stored one thrown late): it is now the current blow. */
    public void begin(Moveset.Postures postures, Step step, long at) {
        data = postures;
        blow = step.blow();
        blowEnd = step.end();
        due = at + step.ticks();
        begunAt = at;
        cancelled = false;
        has = true;
        stored = false;
    }

    /** The server's real ticks to hit for the current blow (combat slice 1c): it is due {@code ticks} after it began. False when no blow is current. */
    public boolean retime(int ticks) {
        if (!has || cancelled) {
            return false;
        }
        due = begunAt + ticks;
        return true;
    }

    /** The tick the current blow began (its click, or the chain tick for a stored one). */
    public long begunAt() {
        return begunAt;
    }

    /** A click was stored (the server stores it too): it is thrown at {@code startAt}. */
    public void store(long startAt) {
        store(startAt, StrikeMovement.Move.STANDING);
    }

    /** A click with {@code move} was stored: it is thrown at {@code startAt} as the blow of that movement. */
    public void store(long startAt, StrikeMovement.Move move) {
        stored = true;
        storedAt = startAt;
        storedMove = move;
    }

    public boolean stored() {
        return stored;
    }

    public long storedAt() {
        return storedAt;
    }

    /** The stored click is thrown now: the blow it throws, from where the current blow ends (null when the table names none). */
    public Step fire(Moveset.Postures postures, long at) {
        stored = false;
        if (!has || cancelled || data != postures) {
            return Step.NONE;
        }
        return fresh(postures, blowEnd, at, storedMove);
    }

    /** The own blow was cancelled (a feint, a hit, a dodge, a stagger, an item switch): it holds its time until due, leaves no recovery, drops the stored click. */
    public void cancelled() {
        if (has) {
            cancelled = true;
        }
        stored = false;
    }

    /** The server dropped the stored click. */
    public void clearStored() {
        stored = false;
    }

    /** True while a blow is recovering after its contact, or loading (the nothing-click waits it out too). */
    public boolean busy(Moveset.Postures postures, long now) {
        return has && data == postures && now < due + (cancelled ? 0 : postures.recoverAfter());
    }

    public void forget() {
        has = false;
        stored = false;
        cancelled = false;
        data = null;
        due = Long.MIN_VALUE;
    }

    /** Everything, including the last posture signal (logout). */
    public void reset() {
        forget();
        signal = Posture.CARRY;
    }
}
