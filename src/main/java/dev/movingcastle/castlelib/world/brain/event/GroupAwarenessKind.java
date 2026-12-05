package dev.movingcastle.castlelib.world.brain.event;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.world.brain.BrainClock;
import dev.movingcastle.castlelib.world.brain.BrainOrders;
import dev.movingcastle.castlelib.world.brain.GroupTargetHold;
import dev.movingcastle.castlelib.world.brain.Order;
import dev.movingcastle.castlelib.world.brain.WorldBrainConfig;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ExplosionEvent;

/**
 * PROVISIONAL(ga): group awareness prototype, part 1 (user's investigation brief 2026-12-04; default off, not for the demo pack). An
 * explosion ({@link ExplosionEvent.Detonate}) makes the mobs of the entity tag {@code castlelib:world_brain/group_awareness} within
 * hearing react by cell: the cell of a mob is floor(position / cell size), worked out when the blast goes off (vanilla's own entity
 * sections are the grid; nothing is kept up to date). In each cell the mob nearest the blast is the leader and reacts at once; up to
 * {@code maxGroupSize} others follow a staggered 0.2 to 0.5 s later, each stepping away from the blast. After {@code awarenessTicks}
 * their own AI takes over. The knobs are in the server TOML ({@link WorldBrainConfig}), not in the instance file.
 */
public final class GroupAwarenessKind implements EventKind {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "group_awareness");
    /** At most this many leader sight checks per blast; cells past it take the verdict "unseen". */
    static final int MAX_RAYS = 8;
    /** Rays per cast step. */
    private static final int RAYS_PER_STEP = 4;
    /** Candidates looked at per cells step. */
    private static final int CELLS_PER_STEP = 32;
    private static final int ORDERS_PER_RUN = 4;

    public GroupAwarenessKind() {
    }

    /** One member of a cast. */
    record Cand(int id, double distSqr, long cell) {
    }

    /** What a finished cast decided, kept beside its {@link EventCast} (members are ids in this order). */
    static final class Plan {
        int[] ids = new int[0];
        int[] delays = new int[0];
        boolean[] leader = new boolean[0];
        long[] cells = new long[0];
        boolean[] seen = new boolean[0];
        double[] threat = new double[0];
        /** PROVISIONAL(ga) part 2: the member's cell shares its leader's target (the cause entity) instead of steering. */
        boolean[] share = new boolean[0];
        int rays;
    }

    private static final WeakHashMap<EventCast, Plan> PLANS = new WeakHashMap<>();
    private static Plan lastPlan;
    private static int lastRays;

    static void init() {
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, GroupAwarenessKind::onDetonate);
    }

    private static void onDetonate(ExplosionEvent.Detonate event) {
        if (!WorldBrainConfig.gaEnabled()) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Explosion ex = event.getExplosion();
        LivingEntity src = ex.getIndirectSourceEntity();
        double reach = ex.radius() * WorldBrainConfig.gaHearingFactor();
        EventRunner.trigger(level, ID, new EventCause(ex.center(), src == null ? -1 : src.getId(), "an explosion", EventCause.Kind.BLAST, reach));
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Nullable
    @Override
    public EventCause causeAt(ServerLevel level, EventEntry entry, Vec3 pos) {
        return null; // only a real explosion raises this event
    }

    @Override
    public CastJob beginCast(ServerLevel level, EventEntry entry, EventCause cause) {
        return new GaCast(level, cause);
    }

    /** A static, non-capturing test: the type is in the group awareness tag. */
    private static final class InTag implements Predicate<Mob> {
        @Override
        public boolean test(Mob m) {
            return BrainOrders.inGroup(m.getType());
        }
    }

    private static final InTag IN_TAG = new InTag();

    /** Cell, then distance to the blast, then id. */
    private static final class ByCell implements Comparator<Cand> {
        @Override
        public int compare(Cand a, Cand b) {
            int c = Long.compare(a.cell(), b.cell());
            if (c == 0) {
                c = Double.compare(a.distSqr(), b.distSqr());
            }
            return c != 0 ? c : Integer.compare(a.id(), b.id());
        }
    }

    /** Leaders by distance to the blast (the nearest cells get the rays). */
    private static final class ByDistance implements Comparator<Cand> {
        @Override
        public int compare(Cand a, Cand b) {
            int c = Double.compare(a.distSqr(), b.distSqr());
            return c != 0 ? c : Integer.compare(a.id(), b.id());
        }
    }

    /** The cast in slices: gather, cells, rays, the plan. */
    private static final class GaCast implements CastJob {
        private final ServerLevel level;
        private final EventCause cause;
        private final Vec3 blast;
        private final double reach;
        private final int cellSize;
        private int phase;
        private List<Mob> found = List.of();
        private int cursor;
        private final List<Cand> cands = new ArrayList<>();
        private final List<Cand> leaders = new ArrayList<>();
        private final List<Cand> followers = new ArrayList<>();
        private int rayCursor;
        private int rays;
        private boolean[] leaderSeen;
        private EventCast result;

        GaCast(ServerLevel level, EventCause cause) {
            this.level = level;
            this.cause = cause;
            this.blast = cause.pos();
            this.reach = cause.reach();
            this.cellSize = WorldBrainConfig.gaCellSize();
        }

        @Override
        public boolean step() {
            boolean timed = BrainClock.stageTiming();
            long t0 = timed ? System.nanoTime() : 0L;
            long k0 = timed ? BrainClock.stageClock() : 0L;
            switch (phase) {
                case 0 -> {
                    AABB box = new AABB(blast, blast).inflate(reach);
                    found = level.getEntitiesOfClass(Mob.class, box, IN_TAG);
                    phase = 1;
                    if (timed) {
                        BrainClock.recordStage(BrainClock.Stage.GA_GATHER, System.nanoTime() - t0, k0);
                    }
                    return false;
                }
                case 1 -> {
                    int end = Math.min(found.size(), cursor + CELLS_PER_STEP);
                    double reachSqr = reach * reach;
                    for (; cursor < end; cursor++) {
                        Mob m = found.get(cursor);
                        double d2 = m.position().distanceToSqr(blast);
                        if (d2 > reachSqr || !BrainOrders.acceptsGroup(m)) {
                            continue;
                        }
                        int cx = Mth.floor(m.getX() / cellSize);
                        int cy = Mth.floor(m.getY() / cellSize);
                        int cz = Mth.floor(m.getZ() / cellSize);
                        cands.add(new Cand(m.getId(), d2, BlockPos.asLong(cx, cy, cz)));
                    }
                    if (cursor >= found.size()) {
                        cands.sort(new ByCell());
                        splitCells();
                        found = List.of();
                        phase = 2;
                        leaders.sort(new ByDistance());
                        leaderSeen = new boolean[leaders.size()];
                    }
                    if (timed) {
                        BrainClock.recordStage(BrainClock.Stage.GA_CELLS, System.nanoTime() - t0, k0);
                    }
                    return false;
                }
                case 2 -> {
                    int budget = RAYS_PER_STEP;
                    while (budget > 0 && rayCursor < leaders.size() && rayCursor < MAX_RAYS) {
                        leaderSeen[rayCursor] = sees(leaders.get(rayCursor));
                        rayCursor++;
                        rays++;
                        budget--;
                    }
                    if (rayCursor >= leaders.size() || rayCursor >= MAX_RAYS) {
                        phase = 3;
                    }
                    if (timed) {
                        BrainClock.recordStage(BrainClock.Stage.GA_RAY, System.nanoTime() - t0, k0);
                    }
                    return false;
                }
                default -> {
                    result = finish();
                    if (timed) {
                        BrainClock.recordStage(BrainClock.Stage.GA_ORDERS, System.nanoTime() - t0, k0);
                    }
                    return true;
                }
            }
        }

        /** Sorted by cell: the first of each cell is its leader, the next ones (up to the cap) its followers. */
        private void splitCells() {
            int cap = WorldBrainConfig.gaMaxGroupSize();
            long cell = 0L;
            int inCell = 0;
            for (int i = 0, n = cands.size(); i < n; i++) {
                Cand c = cands.get(i);
                if (i == 0 || c.cell() != cell) {
                    cell = c.cell();
                    inCell = 0;
                    leaders.add(c);
                } else if (inCell <= cap) {
                    followers.add(c);
                }
                inCell++; // after the leader it is 1, so "inCell <= cap" admits exactly cap followers
            }
        }

        /** One leader's sight check, to the blast or to the blast's cause entity. */
        private boolean sees(Cand leader) {
            long r0 = BrainClock.stageTiming() ? BrainClock.stageClock() : 0L;
            boolean seen = false;
            if (level.getEntity(leader.id()) instanceof Mob m) {
                Entity target = cause.alarmedId() >= 0 ? level.getEntity(cause.alarmedId()) : null;
                if (target != null) {
                    seen = m.getSensing().hasLineOfSight(target);
                } else {
                    seen = level.clip(new ClipContext(m.getEyePosition(), blast, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, m))
                            .getType() == HitResult.Type.MISS;
                }
            }
            if (r0 != 0L) {
                BrainClock.recordSub(BrainClock.Stage.GA_RAY, r0);
            }
            return seen;
        }

        /** Whether the blast's cause entity is a valid target for this leader (alive, same level, not creative or spectator, vanilla's combat check). */
        private boolean shareable(int leaderId) {
            if (cause.alarmedId() < 0) {
                return false;
            }
            return level.getEntity(leaderId) instanceof Mob m && level.getEntity(cause.alarmedId()) instanceof LivingEntity t
                    && GroupTargetHold.validTarget(m, t)
                    // ga2b: the leader must detect the cause by vanilla's own rule (invisibility scaling, TargetingConditions.java:77-79);
                    // `sees` stays the raw ray because the blast itself is visible even when its cause is not.
                    && GroupTargetHold.detects(m, t);
        }

        private EventCast finish() {
            int min = WorldBrainConfig.gaStaggerMin();
            int max = Math.max(min, WorldBrainConfig.gaStaggerMax());
            int n = leaders.size() + followers.size();
            Plan p = new Plan();
            p.ids = new int[n];
            p.delays = new int[n];
            p.leader = new boolean[n];
            p.cells = new long[n];
            p.seen = new boolean[n];
            p.threat = new double[n];
            p.share = new boolean[n];
            p.rays = rays;
            List<Integer> members = new ArrayList<>(n);
            int at = 0;
            for (int i = 0; i < leaders.size(); i++) {
                Cand c = leaders.get(i);
                boolean seen = i < MAX_RAYS && leaderSeen[i];
                double threat = reach <= 0.0 ? 0.0 : Mth.clamp(1.0 - Math.sqrt(c.distSqr()) / reach, 0.0, 1.0);
                p.ids[at] = c.id();
                p.leader[at] = true;
                p.cells[at] = c.cell();
                p.seen[at] = seen;
                p.threat[at] = threat;
                p.share[at] = seen && shareable(c.id());
                members.add(c.id());
                at++;
            }
            // followers take their leader's verdict (same cell)
            for (Cand c : followers) {
                p.ids[at] = c.id();
                p.delays[at] = (int) Math.round(min + HerdFlightKind.frac(c.id(), 5) * (max - min));
                p.cells[at] = c.cell();
                for (int j = 0; j < leaders.size(); j++) {
                    if (leaders.get(j).cell() == c.cell()) {
                        p.seen[at] = p.seen[j];
                        p.threat[at] = p.threat[j];
                        p.share[at] = p.share[j];
                        break;
                    }
                }
                members.add(c.id());
                at++;
            }
            EventCast cast = new EventCast(List.copyOf(members), null, new ArrayList<String>());
            PLANS.put(cast, p);
            return cast;
        }

        @Override
        public EventCast result() {
            return result;
        }
    }

    @Override
    public void onStart(ServerLevel level, EventEntry entry, RunningEvent event) {
        Plan p = PLANS.get(event.cast);
        lastPlan = p;
        lastRays = p == null ? 0 : p.rays;
    }

    @Override
    public void tell(ServerLevel level, EventEntry entry, RunningEvent event) {
    }

    @Override
    public int windowTicks(EventEntry entry) {
        return (int) entry.num("window_ticks", 0.0);
    }

    @Override
    public boolean act(ServerLevel level, EventEntry entry, RunningEvent ev) {
        Plan p = PLANS.get(ev.cast);
        if (p == null) {
            return true;
        }
        boolean timed = BrainClock.stageTiming();
        long t0 = timed ? System.nanoTime() : 0L;
        long k0 = timed ? BrainClock.stageClock() : 0L;
        Vec3 blast = ev.cause.pos();
        double flee = WorldBrainConfig.gaFleeDistance();
        int aware = WorldBrainConfig.gaAwarenessTicks();
        int end = Math.min(p.ids.length, ev.cursor + ORDERS_PER_RUN);
        LivingEntity target = ev.cause.alarmedId() >= 0 && level.getEntity(ev.cause.alarmedId()) instanceof LivingEntity le ? le : null;
        for (; ev.cursor < end; ev.cursor++) {
            if (!(level.getEntity(p.ids[ev.cursor]) instanceof Mob m)) {
                continue;
            }
            if (target != null && p.share[ev.cursor] && GroupTargetHold.give(m, target, p.delays[ev.cursor], aware)) {
                continue; // a member with a share does not steer away
            }
            Vec3 away = new Vec3(m.getX() - blast.x, 0.0, m.getZ() - blast.z);
            Vec3 heading = away.horizontalDistanceSqr() < 1.0E-6 ? null : away.normalize();
            // the flee runs to a point `amount` from `pos` (the blast): so the amount is the member's own distance plus the flee distance
            double amount = Math.sqrt(away.horizontalDistanceSqr()) + flee;
            BrainOrders.giveGroup(m, Order.fleeFrom(blast, amount, heading, 1.0, p.delays[ev.cursor], aware));
        }
        if (timed) {
            BrainClock.recordStage(BrainClock.Stage.GA_ORDERS, System.nanoTime() - t0, k0);
        }
        return ev.cursor >= p.ids.length;
    }

    /** Test seam: the last accepted cast as {@code id, cellX, cellY, cellZ, leader, startDelay, seen, threatMilli} per member. */
    public static long[][] lastCast() {
        Plan p = lastPlan;
        if (p == null) {
            return new long[0][];
        }
        long[][] out = new long[p.ids.length][];
        for (int i = 0; i < out.length; i++) {
            long c = p.cells[i];
            out[i] = new long[] {p.ids[i], BlockPos.getX(c), BlockPos.getY(c), BlockPos.getZ(c), p.leader[i] ? 1 : 0, p.delays[i],
                    p.seen[i] ? 1 : 0, Math.round(p.threat[i] * 1000.0), p.share[i] ? 1 : 0};
        }
        return out;
    }

    /** Test seam: the sight checks the last accepted cast spent. */
    public static int lastRays() {
        return lastRays;
    }

    /** Test seam: forgets the last cast. */
    public static void forget() {
        lastPlan = null;
        lastRays = 0;
    }
}
