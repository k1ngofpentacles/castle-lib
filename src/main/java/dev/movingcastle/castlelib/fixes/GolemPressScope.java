package dev.movingcastle.castlelib.fixes;

/** Per-thread "the golem press is taking items right now" flag, set around {@code InvHelper.takeFromNeighboursOrPlayer}. */
public final class GolemPressScope {
    private static final ThreadLocal<Boolean> ACTIVE = new ThreadLocal<>();

    private GolemPressScope() {
    }

    /** Sets the flag fresh (no counter): a call that left it set by an exception is repaired by the next press call. */
    public static void enter() {
        ACTIVE.set(Boolean.TRUE);
    }

    public static void exit() {
        ACTIVE.remove();
    }

    public static boolean active() {
        return ACTIVE.get() != null;
    }
}
