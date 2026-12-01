package dev.movingcastle.castlelib.mobcast;

/** Every tuning number of the mob casting API, in one place. */
public final class MobCastTuning {
    private MobCastTuning() {}

    // PROVISIONAL(L1-1): a kit's default budget capacity, in vis
    public static final int DEFAULT_CAPACITY_VIS = 50;
    // PROVISIONAL(L1-2): ticks after the target is lost during which the goal still refills a budget below capacity
    public static final int REFILL_AFTER_TARGET_TICKS = 600;
    // PROVISIONAL(L1-3): a telegraph cancelled by damage still starts the move's cooldown
    public static final boolean CANCELLED_TELEGRAPH_STARTS_COOLDOWN = true;

    /** The window of a {@code then} that names none, in ticks. */
    public static final int THEN_WINDOW_TICKS = 40;
    /** The goal priority {@code CastKits.attach(Mob)} uses. 1, above attack goals (usually 2+): the cast goal only runs
     *  while a move is pickable, then hands back. At 2 the host cultist cleric's ranged goal (2) starved it (GameTest, 2026-12-01). */
    public static final int GOAL_PRIORITY = 1;
    /** The goal refills the budget on every this-many ticks of its own tick. */
    public static final int REFILL_EVERY_TICKS = 5;
}
