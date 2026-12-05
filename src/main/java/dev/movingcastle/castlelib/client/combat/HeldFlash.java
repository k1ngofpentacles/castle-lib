package dev.movingcastle.castlelib.client.combat;

import java.util.function.Predicate;

/**
 * lq-406c: the one perfect-block flash the local blocker's first-person camera draws a second time over the hand pass. At most one flash
 * (two particles) at a time: a new flash replaces the old, and the holder empties itself once every held particle is dead. Pure (no
 * Minecraft types) so it runs in the headless test; the over-hand draw that used it (FlashOverHand) is retired (lq-406e part 3); the gate and the holder stay for the tests. No allocation after
 * construction.
 */
public final class HeldFlash<T> {
    private final Predicate<T> alive;
    private T first;
    private T second;

    public HeldFlash(Predicate<T> alive) {
        this.alive = alive;
    }

    /** Replaces whatever was held with this flash's particles (either may be null). */
    public void set(T a, T b) {
        this.first = a;
        this.second = b;
    }

    public void clear() {
        this.first = null;
        this.second = null;
    }

    /** True while a held particle lives; drops the dead ones, so the holder is empty once the flash ends. */
    public boolean live() {
        if (first != null && !alive.test(first)) first = null;
        if (second != null && !alive.test(second)) second = null;
        return first != null || second != null;
    }

    public T first() {
        return first;
    }

    public T second() {
        return second;
    }

    /** The camera gate: the draw happens only in a first-person camera on the local player, with the hand pass drawn. */
    public static boolean gate(boolean firstPerson, boolean cameraIsLocalPlayer, boolean hideGui) {
        return firstPerson && cameraIsLocalPlayer && !hideGui;
    }
}
