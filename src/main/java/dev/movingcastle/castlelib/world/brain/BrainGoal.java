package dev.movingcastle.castlelib.world.brain;

import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * The one goal the brain adds to a mob (flags MOVE and LOOK), the first time the mob is given an order. It is usable only while
 * an order is active and its start delay has passed. Path requests go through the per-tick ration in {@link BrainOrders}; a
 * goal that gets no token waits for the next tick (the wait counts toward the expiry).
 */
public final class BrainGoal extends Goal {
    private static final int MAX_REQUESTS = 4;
    private static final double ARRIVE_SQR = 2.25;
    /** PROVISIONAL(wb-21): flee targets tried when no path is found (straight away, then 45 degrees either side,
     *  shorter), like vanilla panic trying several points; each try is one ration token. */
    static final int FLEE_TRIES = 3;
    /** A ground mob in the air cannot plan a path (vanilla canUpdatePath); wait at most this long for it to land. */
    private static final int AIRBORNE_WAIT = 40;

    private final Mob mob;
    Order order;
    private long givenAt;
    private long startAt;
    private long expireAt;
    BrainOrders.TraceEntry entry;
    private int requests;
    private long firstRequestTick = -1;
    private boolean flightDone;
    private int airborne;
    /** Ticks past a startle's expiry in which a flee given late still gets the startle's bolt. */
    private static final int BOLT_WINDOW = 40;

    BrainGoal(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    void assign(Order o, long now, BrainOrders.TraceEntry traceEntry) {
        this.order = o;
        this.givenAt = now;
        this.startAt = now + Math.max(0, o.startDelay());
        this.expireAt = now + Math.max(1, o.expiry());
        this.entry = traceEntry;
        this.requests = 0;
        this.firstRequestTick = -1;
        this.flightDone = false;
        this.airborne = 0;
    }

    /** The tick the first path request of the current order started, or -1. */
    long firstRequestTick() {
        return firstRequestTick;
    }

    boolean active() {
        return order != null;
    }

    /** Set while a removal of this goal is queued on the near pulse class (part 1f). */
    boolean removalQueued;
    /** The expiry check of this goal waiting in the near pulse class's due-time queue, or null (part 1f). */
    BrainClock.WorkItem expiryItem;

    long expireAt() {
        return expireAt;
    }

    void finish(String outcome) {
        if (entry != null) {
            entry.outcome = outcome;
        }
        order = null;
        entry = null;
        if (expiryItem != null) {
            // the order is over: its expiry check is not needed, and an idle brain keeps no item in the clock
            BrainClock.WorkItem item = expiryItem;
            expiryItem = null;
            BrainClock.cancel(WorkClass.NEAR_PULSE, item);
        }
        if (!"replaced".equals(outcome) && !"left".equals(outcome)) {
            BrainOrders.queueRemoval(this, mob);
        }
    }

    private long now() {
        return mob.level().getGameTime();
    }

    @Override
    public boolean canUse() {
        if (order == null) {
            return false;
        }
        long t = now();
        if (t >= expireAt) {
            finish("expired");
            return false;
        }
        return t >= startAt;
    }

    @Override
    public boolean canContinueToUse() {
        if (order == null) {
            return false;
        }
        if (now() >= expireAt) {
            finish("expired");
            return false;
        }
        return true;
    }

    @Override
    public void start() {
        flightDone = false;
        requests = 0;
        airborne = 0;
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        Order o = order;
        if (o == null || !(mob.level() instanceof ServerLevel level)) {
            return;
        }
        switch (o.kind()) {
            case GO_TO -> tickGoTo(level, o);
            case FLEE_FROM -> tickFlee(level, o);
            case STAY_NEAR -> tickStay(level, o);
            case WATCH -> tickWatch(o);
        }
    }

    /** The tick a WATCH order's hold ends (its start plus its ticks). */
    private long watchUntil() {
        return startAt + (long) order.amount();
    }

    /**
     * lq-333 p2c: stand still, face {@code pos}; when the ticks are done the chained order (if any) takes over at once (its start
     * delay is ignored, its expiry counts from now), and the startle's bolt plays. A WATCH with nothing chained just ends.
     */
    private void tickWatch(Order o) {
        mob.getNavigation().stop();
        // lq-333 p2c2: the startle owes its bolt to the flee that follows it (played at that flee's first path request)
        BrainOrders.oweBolt(mob, expireAt + BOLT_WINDOW); // p2c3: kept on the per-mob record, so it outlives this goal
        Order next = o.next();
        if (now() < watchUntil() || next == null) {
            // keeps watching until a flee is chained or the order's expiry passes; a lone startle plays no bolt unless a flee
            // reaches this mob within BOLT_WINDOW ticks of the expiry (a late act; the flee is then the startle's own run)
            mob.getLookControl().setLookAt(o.pos().x, o.pos().y, o.pos().z);
            return;
        }
        if (entry != null) {
            entry.outcome = "watched, then " + next.kind();
        }
        this.order = next;
        this.startAt = now();
        this.expireAt = now() + Math.max(1, next.expiry() - Math.max(0, next.startDelay()));
        this.requests = 0;
        this.firstRequestTick = -1;
        this.flightDone = false;
        this.airborne = 0;
    }

    /** Chains {@code next} after a running WATCH. False when the current order is not a WATCH (or its hold is over). */
    boolean chainAfterWatch(Order next) {
        if (order == null || order.kind() != Order.Kind.WATCH || now() >= expireAt) {
            return false;
        }
        order = order.andThen(next);
        return true;
    }

    private void tickGoTo(ServerLevel level, Order o) {
        if (mob.distanceToSqr(o.pos()) <= ARRIVE_SQR) {
            Order next = o.next();
            if (next != null) {
                // the chained order (go there, then stay near) takes over at once; its expiry counts from the original give
                if (entry != null) {
                    entry.outcome = "arrived, then " + next.kind();
                }
                this.order = next;
                this.startAt = now();
                this.expireAt = givenAt + Math.max(1, next.expiry());
                this.requests = 0;
                mob.getNavigation().stop();
                return;
            }
            finish("arrived");
            return;
        }
        if (mob.getNavigation().isDone()) {
            if (requests >= MAX_REQUESTS) {
                finish("stuck");
                return;
            }
            request(level, o.pos(), o.speed());
        }
    }

    private void tickFlee(ServerLevel level, Order o) {
        boolean retry = requests > 0 && !flightDone && requests < FLEE_TRIES && mob.getNavigation().isDone();
        if (requests == 0 || retry) {
            if (!canPathNow()) {
                return; // in the air (a hopping rabbit, a fresh spawn): a request now would fail; ask again next tick
            }
            Vec3 dir = o.heading();
            if (dir == null || dir.horizontalDistanceSqr() < 1.0E-6) {
                dir = mob.position().subtract(o.pos());
            }
            dir = new Vec3(dir.x, 0.0, dir.z);
            if (dir.lengthSqr() < 1.0E-6) {
                double a = mob.getRandom().nextDouble() * Math.PI * 2.0;
                dir = new Vec3(Math.cos(a), 0.0, Math.sin(a));
            }
            dir = dir.normalize();
            double dist = o.amount();
            if (requests > 0) {
                // a wall or a drop at the first point: turn 45 degrees (one side, then the other) and run a bit less far
                double a = (requests % 2 == 1 ? 1.0 : -1.0) * Math.PI / 4.0;
                dir = new Vec3(dir.x * Math.cos(a) - dir.z * Math.sin(a), 0.0, dir.x * Math.sin(a) + dir.z * Math.cos(a));
                dist *= 0.7;
            }
            Vec3 target = new Vec3(o.pos().x + dir.x * dist, mob.getY(), o.pos().z + dir.z * dist);
            // with no ration token the request is not made and requests stays 0: asked again next tick
            int before = requests;
            request(level, ground(level, target), o.speed());
            if (before == 0 && requests > 0 && BrainOrders.takeOwedBolt(mob, now())) {
                dev.movingcastle.castlelib.world.brain.event.BrainTells.bolt(level, mob);
            }
            return;
        }
        if (mob.getNavigation().isDone()) {
            finish(flightDone ? "fled" : "nopath");
        }
    }

    /** Whether the navigation can plan now: a ground mob must stand, swim or ride (vanilla canUpdatePath). */
    private boolean canPathNow() {
        if (!(mob.getNavigation() instanceof GroundPathNavigation) || mob.onGround() || mob.isInLiquid() || mob.isPassenger()) {
            return true;
        }
        return ++airborne > AIRBORNE_WAIT;
    }

    private void tickStay(ServerLevel level, Order o) {
        if (!mob.getNavigation().isDone()) {
            return;
        }
        double r = Math.max(1.0, o.amount());
        if (mob.position().distanceToSqr(o.pos()) > r * r) {
            request(level, ground(level, o.pos()), o.speed());
        } else if (mob.getRandom().nextInt(40) == 0) {
            double a = mob.getRandom().nextDouble() * Math.PI * 2.0;
            double d = mob.getRandom().nextDouble() * r;
            request(level, ground(level, new Vec3(o.pos().x + Math.cos(a) * d, mob.getY(), o.pos().z + Math.sin(a) * d)), o.speed());
        }
    }

    /** A path request through the ration. Returns whether it was made (and found a path). */
    private boolean request(ServerLevel level, Vec3 to, double speed) {
        if (!BrainOrders.takeRation(level)) {
            return false;
        }
        requests++;
        if (firstRequestTick < 0) {
            firstRequestTick = level.getGameTime();
        }
        long p0 = BrainClock.stageTiming() ? System.nanoTime() : 0L;
        boolean ok = mob.getNavigation().moveTo(to.x, to.y, to.z, speed);
        if (p0 != 0L) {
            BrainClock.recordStage(BrainClock.Stage.PATH_REQUEST, System.nanoTime() - p0);
        }
        if (order != null && order.kind() == Order.Kind.FLEE_FROM) {
            flightDone = ok;
        }
        return ok;
    }

    /** The walkable height at the target when its chunk is loaded; otherwise the mob's own height. */
    private Vec3 ground(ServerLevel level, Vec3 p) {
        BlockPos bp = BlockPos.containing(p.x, mob.getY(), p.z);
        if (!level.hasChunkAt(bp)) {
            return new Vec3(p.x, mob.getY(), p.z);
        }
        int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(p.x), Mth.floor(p.z));
        // only follow the surface when it is near the mob; a roof or a cliff far off would send it somewhere it cannot go
        double y = Math.abs(h - mob.getY()) <= 8.0 ? h : mob.getY();
        return new Vec3(p.x, y, p.z);
    }
}
