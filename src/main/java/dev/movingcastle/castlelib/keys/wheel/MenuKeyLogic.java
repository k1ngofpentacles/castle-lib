package dev.movingcastle.castlelib.keys.wheel;

/**
 * The menu key's state machine (design record section 4; consult round 3). Pure: time is passed in (seconds, any
 * monotonic origin), nothing here touches the client, so it is unit-tested headless.
 *
 * <p>Flow: key DOWN starts a hold. Released before {@code holdSeconds} it is a TAP: the last menu opens if it is still
 * available, otherwise the wheel opens LATCHED (stays open; mouse movement picks; {@link #confirmClick} or the key again
 * confirms; {@link #cancel} cancels) {@code PROVISIONAL(wheel-tap-latch)}. Held past the threshold the wheel fades in
 * over {@code fadeInSeconds}; release opens the picked slot, or cancels when nothing is picked (dead zone); either way
 * the wheel then fades out over {@code fadeOutSeconds}. Outcomes are returned, the caller acts on them.
 *
 * <p>Slots are indices into the available-menu list the caller read once at key down.
 */
public final class MenuKeyLogic {
    /** What the wheel is doing. {@code DOWN} = key held, threshold not reached: draw nothing. */
    public enum Phase { CLOSED, DOWN, OPENING, OPEN, CLOSING, LATCHED }

    public enum Kind { NONE, OPEN_MENU, CANCEL }

    /** What the caller must do: open slot {@code slot} (when {@code kind == OPEN_MENU}) or nothing. */
    public record Outcome(Kind kind, int slot) {
        public static final Outcome NONE = new Outcome(Kind.NONE, -1);
        public static final Outcome CANCEL = new Outcome(Kind.CANCEL, -1);

        public static Outcome open(int slot) {
            return new Outcome(Kind.OPEN_MENU, slot);
        }
    }

    /** Timing and picking numbers (client config, section menuWheel). */
    public record Params(double holdSeconds, double fadeInSeconds, double fadeOutSeconds,
                         double deadZonePx, double clampPx, double hysteresisDeg) {
        public static final Params DEFAULT = new Params(0.12, 0.15, 0.1, 20, 48, 4);
    }

    private enum Mode { IDLE, HELD, LATCHED, CLOSING }

    private Params params = Params.DEFAULT;
    private Mode mode = Mode.IDLE;
    private double downAt;
    private double fadeStart;
    private double closeAt;
    private double closeFrom;
    private int n;
    private int lastSlot = -1;
    /** The slot held in the fixed socket (the top of the iris). */
    private int slot = -1;
    /** Unwrapped visual turn, in slots: from, target, and when the last notch started. */
    private double turnFrom;
    private double turnTarget;
    private double turnAt;
    private boolean swallowRelease;
    private boolean frozen;

    /** Key went down. {@code lastSlot} is the last menu's index in the list (-1 when none or unavailable). */
    public Outcome keyDown(double now, Params p, int menuCount, int lastSlot) {
        if (mode == Mode.LATCHED && !frozen) {
            swallowRelease = true;
            return confirm(now);
        }
        if (menuCount <= 0 || mode == Mode.LATCHED) {
            return Outcome.NONE;
        }
        params = p;
        mode = Mode.HELD;
        downAt = now;
        n = Math.min(menuCount, WheelPick.MAX_MENUS);
        this.lastSlot = lastSlot >= 0 && lastSlot < n ? lastSlot : -1;
        clearPick(now);
        swallowRelease = false;
        frozen = false;
        return Outcome.NONE;
    }

    /** Key went up. */
    public Outcome keyUp(double now) {
        if (swallowRelease) {
            swallowRelease = false;
            return Outcome.NONE;
        }
        if (mode != Mode.HELD) {
            return Outcome.NONE;
        }
        if (now - downAt < params.holdSeconds()) {
            if (lastSlot >= 0) {
                int s = lastSlot;
                mode = Mode.IDLE;
                return Outcome.open(s);
            }
            mode = Mode.LATCHED;
            fadeStart = now;
            clearPick(now);
            return Outcome.NONE;
        }
        return confirm(now);
    }

    /** A left click while latched confirms. Ignored otherwise. */
    public Outcome confirmClick(double now) {
        return mode == Mode.LATCHED && !frozen ? confirm(now) : Outcome.NONE;
    }

    /** Esc or right click: cancel a held or latched wheel (the release of a held key is then swallowed). */
    public Outcome cancel(double now) {
        if (mode != Mode.HELD && mode != Mode.LATCHED) {
            return Outcome.NONE;
        }
        swallowRelease = mode == Mode.HELD;
        startClosing(now);
        return Outcome.CANCEL;
    }

    /** Hard stop with no fade and no outcome (a screen opened, the player left). */
    public void reset() {
        mode = Mode.IDLE;
        swallowRelease = false;
        frozen = false;
        clearPick(0);
    }

    /**
     * One scroll notch while the key is held or the wheel is latched (not frozen): the socket moves one slot, wrapping.
     * {@code delta > 0} (wheel up) turns back, {@code delta < 0} (wheel down) forward; the visual turn eases over
     * {@link #TURN_SECONDS}. Ignored for fewer than two menus.
     */
    public void scroll(double now, double delta) {
        if ((mode != Mode.HELD && mode != Mode.LATCHED) || n < 2 || delta == 0.0) {
            return; // the debug hold (frozen) turns too, so the harness can film the scroll
        }
        turnFrom = turn(now);
        turnTarget += delta > 0 ? -1 : 1;
        turnAt = now;
        slot = Math.floorMod((int) Math.round(turnTarget), n);
    }

    /** The visual turn in slots (unwrapped, eased): the item at index {@code i} stands {@code i - turn} slots from the top. */
    public double turn(double now) {
        double f = clamp01((now - turnAt) / TURN_SECONDS);
        double s = f * f * (3.0 - 2.0 * f);
        return turnFrom + (turnTarget - turnFrom) * s;
    }

    /**
     * Debug: holds the wheel open (latched, input ignored) with the socket at the slot nearest {@code dirDeg}
     * ({@code -90} the first menu, {@code +90} the last), or at the last menu for NaN. Used by {@code /castlelib wheel open}.
     */
    public void debugOpen(double now, Params p, int menuCount, int lastSlot, double dirDeg) {
        if (menuCount <= 0) {
            return;
        }
        params = p;
        n = Math.min(menuCount, WheelPick.MAX_MENUS);
        this.lastSlot = lastSlot >= 0 && lastSlot < n ? lastSlot : -1;
        mode = Mode.LATCHED;
        frozen = true;
        swallowRelease = false;
        fadeStart = now;
        clearPick(now);
        if (!Double.isNaN(dirDeg)) {
            debugDir(now, dirDeg);
        }
    }

    /** Debug: move the socket of an already debug-opened wheel (eased turn, no fade restart). */
    public void debugDir(double now, double dirDeg) {
        if (mode != Mode.LATCHED || !frozen || Double.isNaN(dirDeg) || n < 1) {
            return;
        }
        int s = (int) Math.round((Math.max(-90, Math.min(90, dirDeg)) + 90.0) / 180.0 * (n - 1));
        if (s == slot) {
            return;
        }
        turnFrom = turn(now);
        turnTarget = s;
        turnAt = now;
        slot = s;
    }

    /** Debug close: starts the fade-out with no outcome. */
    public void debugClose(double now) {
        if (mode == Mode.LATCHED || mode == Mode.HELD) {
            startClosing(now);
        }
    }

    /** Advances time: ends the fade-out. Cheap; call only while not idle. */
    public void update(double now) {
        if (mode == Mode.CLOSING && (closeFrom <= 0.0 || now - closeAt >= params.fadeOutSeconds())) {
            mode = Mode.IDLE;
        }
    }

    public boolean isIdle() {
        return mode == Mode.IDLE;
    }

    /** True while the key is held or the wheel is latched by input: the camera must not turn, mouse buttons are ours. */
    public boolean capturesMouse() {
        return (mode == Mode.HELD || mode == Mode.LATCHED) && !frozen;
    }

    public Phase phase(double now) {
        switch (mode) {
            case HELD:
                if (now - downAt < params.holdSeconds()) {
                    return Phase.DOWN;
                }
                return progressIn(now) >= 1.0 ? Phase.OPEN : Phase.OPENING;
            case LATCHED:
                return Phase.LATCHED;
            case CLOSING:
                return Phase.CLOSING;
            default:
                return Phase.CLOSED;
        }
    }

    /** Opacity progress 0..1 (rising while opening, falling while closing). */
    public double t(double now) {
        switch (mode) {
            case HELD:
                return now - downAt < params.holdSeconds() ? 0.0 : progressIn(now);
            case LATCHED:
                return clamp01(params.fadeInSeconds() <= 0 ? 1.0 : (now - fadeStart) / params.fadeInSeconds());
            case CLOSING:
                double f = params.fadeOutSeconds() <= 0 ? 0.0 : 1.0 - (now - closeAt) / params.fadeOutSeconds();
                return closeFrom * clamp01(f);
            default:
                return 0.0;
        }
    }

    /** Motion progress {@code e = 1 - (1 - t)^2}. */
    public double e(double now) {
        double t = t(now);
        return 1.0 - (1.0 - t) * (1.0 - t);
    }

    /** Menu count the wheel was opened with. */
    public int count() {
        return n;
    }

    /** The slot in the socket, or -1 when closed. */
    public int slot() {
        return slot;
    }

    /** Index of the last menu in the open list, or -1 (the pearl). */
    public int lastSlot() {
        return lastSlot;
    }

    private double progressIn(double now) {
        double s = now - downAt - params.holdSeconds();
        return clamp01(params.fadeInSeconds() <= 0 ? 1.0 : s / params.fadeInSeconds());
    }

    private Outcome confirm(double now) {
        Outcome o = slot >= 0 ? Outcome.open(slot) : Outcome.CANCEL;
        startClosing(now);
        return o;
    }

    private void startClosing(double now) {
        closeFrom = t(now);
        closeAt = now;
        mode = Mode.CLOSING;
        frozen = false;
    }

    /** The socket holds the last menu (or the first) when the wheel opens; no turn in progress. */
    private void clearPick(double now) {
        slot = n > 0 ? Math.max(lastSlot, 0) : -1;
        turnFrom = slot;
        turnTarget = slot;
        turnAt = now;
    }

    /** Seconds a scroll notch takes to turn the iris one slot. */
    public static final double TURN_SECONDS = 0.15;

    private static double clamp01(double v) {
        return v < 0 ? 0 : Math.min(1, v);
    }
}
