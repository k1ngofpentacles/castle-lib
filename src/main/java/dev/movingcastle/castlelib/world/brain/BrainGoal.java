package dev.movingcastle.castlelib.world.brain;

import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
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

    private final Mob mob;
    Order order;
    private long givenAt;
    private long startAt;
    private long expireAt;
    BrainOrders.TraceEntry entry;
    private int requests;
    private long firstRequestTick = -1;
    private boolean flightDone;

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
        }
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
        if (requests == 0) {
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
            Vec3 target = new Vec3(o.pos().x + dir.x * o.amount(), mob.getY(), o.pos().z + dir.z * o.amount());
            // with no ration token the request is not made and requests stays 0: asked again next tick
            request(level, ground(level, target), o.speed());
            return;
        }
        if (mob.getNavigation().isDone()) {
            finish(flightDone ? "fled" : "nopath");
        }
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
