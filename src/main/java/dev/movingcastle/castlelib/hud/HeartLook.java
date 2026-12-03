package dev.movingcastle.castlelib.hud;

/**
 * What the health instrument needs to know to draw a heart state: the hook for the later look part (the heart states are
 * reopened and the look is not drawn yet; the health instrument draws NORMAL whatever this says). One reused mutable holder
 * ({@code InstrumentHud} keeps a single instance and refills it while drawing health), so a frame allocates nothing. Pure: no
 * Minecraft classes.
 */
public final class HeartLook {
    /** Vanilla's {@code HeartType.forPlayer} order: poison, then wither, then frozen, else normal. */
    public enum State { NORMAL, POISON, WITHER, FROZEN }

    private boolean poison, wither, frozen, hardcore;
    private double absorption;

    public HeartLook(boolean poison, boolean wither, boolean frozen, double absorption, boolean hardcore) {
        set(poison, wither, frozen, absorption, hardcore);
    }

    /** Refills this holder; absorption is already a fraction (see {@link #absorptionFraction}). */
    public HeartLook set(boolean poison, boolean wither, boolean frozen, double absorption, boolean hardcore) {
        this.poison = poison;
        this.wither = wither;
        this.frozen = frozen;
        this.absorption = absorption;
        this.hardcore = hardcore;
        return this;
    }

    public boolean poison() { return poison; }
    public boolean wither() { return wither; }
    public boolean frozen() { return frozen; }
    /** Absorption as a fraction of max health, 0..1 (the tube's length). */
    public double absorption() { return absorption; }
    public boolean hardcore() { return hardcore; }

    /** The one heart type vanilla would pick from the three flags: poison beats wither beats frozen. */
    public State state() {
        return poison ? State.POISON : wither ? State.WITHER : frozen ? State.FROZEN : State.NORMAL;
    }

    /** Absorption amount over max health, 0..1 (max below 1 counts as 1). */
    public static double absorptionFraction(double absorptionAmount, double maxHealth) {
        double f = absorptionAmount / Math.max(1.0, maxHealth);
        return f <= 0 ? 0 : Math.min(1.0, f);
    }

    /** True when no state applies, so the plain look is drawn. */
    public boolean isNormal() {
        return !poison && !wither && !frozen && absorption <= 0 && !hardcore;
    }
}
