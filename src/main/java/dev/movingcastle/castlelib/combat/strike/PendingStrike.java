package dev.movingcastle.castlelib.combat.strike;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * One queued strike (dropped at the landing: design section 9). {@code ticker} is the attacker's attack-strength ticker as it
 * was before the click; {@code side} the bit sent with its {@code strike} signal; {@code variant} the variant sent with it (a
 * cancel repeats the signal's argument so the watchers' binding finds the same clip). S3c: {@code yaw} is the attacker's
 * facing at the click (the steer limit), {@code trackDeg} the weapon's limit, {@code delivery} the last D ticks (the commit
 * point is {@code due - delivery}), {@code hold} the shortest stun that interrupts the load.
 *
 * <p>A cancelled strike stays queued until its due tick (no new strike may start before it would have landed) and is then
 * dropped by the landing without an attack; {@link #cancelled()} holds the reason, set once.
 */
public final class PendingStrike {
    private final LivingEntity attacker;
    private final LivingEntity target;
    private final ServerLevel level;
    private final ItemStack stack;
    private final int ticker;
    private final int side;
    private final long due;
    private final int variant;
    private final float yaw;
    private final double trackDeg;
    private final int delivery;
    private final int hold;
    private StrikeEvent.Reason cancelled;
    private CastleStrikes.Landing landing;

    public PendingStrike(LivingEntity attacker, LivingEntity target, ServerLevel level, ItemStack stack, int ticker, int side, long due,
                         int variant, float yaw, double trackDeg, int delivery, int hold) {
        this.attacker = attacker;
        this.target = target;
        this.level = level;
        this.stack = stack;
        this.ticker = ticker;
        this.side = side;
        this.due = due;
        this.variant = variant;
        this.yaw = yaw;
        this.trackDeg = trackDeg;
        this.delivery = delivery;
        this.hold = hold;
    }

    /** The one striking: a player, or a mob (lq-344 S4). */
    public LivingEntity attacker() {
        return attacker;
    }

    public LivingEntity target() {
        return target;
    }

    public ServerLevel level() {
        return level;
    }

    public ItemStack stack() {
        return stack;
    }

    public int ticker() {
        return ticker;
    }

    public int side() {
        return side;
    }

    public long due() {
        return due;
    }

    /** The variant the {@code strike} signal carried (0..6). */
    public int variant() {
        return variant;
    }

    /** The attacker's yaw at the click, degrees. */
    public float yaw() {
        return yaw;
    }

    /** The steer limit: the target must lie within this many degrees of {@link #yaw()} at the landing. */
    public double trackDeg() {
        return trackDeg;
    }

    /** D, the last ticks of the wind-up (the delivery). */
    public int delivery() {
        return delivery;
    }

    /** The shortest stun that interrupts the load (before the delivery's floor and the cap). */
    public int hold() {
        return hold;
    }

    /** The first game tick of the delivery: from here shield, item use and cast wait for the landing, and the hold is higher. */
    public long commitPoint() {
        return due - delivery;
    }

    /** Why the strike was cancelled, or null while it stands. */
    public StrikeEvent.Reason cancelled() {
        return cancelled;
    }

    /** A mob's own landing (lq-344 S4, {@code CastleStrikes.windUp}); null: the mob's {@code doHurtTarget}. Always null for a player. */
    CastleStrikes.Landing landing() {
        return landing;
    }

    void landing(CastleStrikes.Landing landing) {
        this.landing = landing;
    }

    private dev.movingcastle.castlelib.combat.posture.Posture postureFrom;
    private dev.movingcastle.castlelib.combat.posture.Posture postureEnd;

    /** Combat slice: the posture a posture weapon's blow was thrown from; null for every other strike. */
    public dev.movingcastle.castlelib.combat.posture.Posture postureFrom() {
        return postureFrom;
    }

    /** Combat slice: the posture the blow ends in at contact; null for every other strike (they leave the posture alone). */
    public dev.movingcastle.castlelib.combat.posture.Posture postureEnd() {
        return postureEnd;
    }

    private String postureBlow;
    private boolean chainMarker;
    private double reachExtra;

    /** Combat slice 1c: blocks added to the landing's reach check (a lunge: the moveset's {@code lunge_reach}); 0 for every other strike. */
    public double reachExtra() {
        return reachExtra;
    }

    void reachExtra(double extra) {
        this.reachExtra = extra;
    }

    /** Combat slice: the name of the table blow ({@code descending}, {@code rising}, ...); null for every other strike. */
    public String postureBlow() {
        return postureBlow;
    }

    void posture(dev.movingcastle.castlelib.combat.posture.Posture from, dev.movingcastle.castlelib.combat.posture.Posture end, String blow) {
        this.postureFrom = from;
        this.postureEnd = end;
        this.postureBlow = blow;
    }

    /**
     * Combat slice 1b: true for the marker that stands for a buffered blow in {@link CombatClock}: it is due at the tick the buffered
     * blow is thrown, is never an attack, and is dropped when the buffer it was made for is gone or replaced.
     */
    public boolean chainMarker() {
        return chainMarker;
    }

    void chainMarker(boolean marker) {
        this.chainMarker = marker;
    }

    void cancel(StrikeEvent.Reason reason) {
        this.cancelled = reason;
    }
}
