package dev.movingcastle.castlelib.world.brain;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

/**
 * The public order API (parts 1c and 1d use it): {@link #give}, {@link #cancel}, {@link #current}. A mob of mode {@code observed}
 * or {@code none}, a kept animal, or a mob on a level where the brain is inactive is refused. The brain goal is added the first
 * time a mob is given an order and kept in a weak map; a short trace is kept only for ordered mobs and freed when the mob leaves.
 */
public final class BrainOrders {
    /** PROVISIONAL(wb-3): the goal priority when the mode entry gives none (just after a type's panic goal). */
    static final int DEFAULT_GOAL_PRIORITY = 2;
    /** wb-4 (chief 2026-12-03, card C2 option a): path requests from orders started per server tick, whole server; pathing
     *  runs in the mob's own goal tick, outside the brain allowance, as vanilla panic's does (one request about 232 us mean). */
    static final int PATH_REQUESTS_PER_TICK = 2;
    private static final int TRACE_LENGTH = 8;

    /** One line of a mob's order history. */
    static final class TraceEntry {
        final long tick;
        final Order.Kind kind;
        String outcome = "active";

        TraceEntry(long tick, Order.Kind kind) {
            this.tick = tick;
            this.kind = kind;
        }
    }

    private static final class Held {
        /** Null while the mob has no order and its goal has been taken off the selector (part 1f). */
        BrainGoal goal;
        /** The first path request tick of the last goal's last order, kept when the goal is removed. */
        long lastFirstRequest = -1;
        final List<TraceEntry> trace = new ArrayList<>();

        Held(BrainGoal goal) {
            this.goal = goal;
        }
    }

    private static final Map<Mob, Held> HELD = new WeakHashMap<>();
    private static long rationTick = Long.MIN_VALUE;
    private static int rationUsed;
    private static int maxStartsPerTick;

    private BrainOrders() {
    }

    static void init() {
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, BrainOrders::onLeave);
    }

    private static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof Mob mob && !HELD.isEmpty()) {
            Held h = HELD.remove(mob);
            if (h != null && h.goal != null) {
                h.goal.finish("left");
            }
        }
    }

    /**
     * Takes the brain goal off a mob that has no order (design: an unordered mob has no brain goal). Queued on the near pulse
     * class, never run inside {@code GoalSelector.tick} (removing a goal while the selector iterates throws); the run checks that
     * no new order came meanwhile. The next order adds a fresh goal.
     */
    static void queueRemoval(BrainGoal goal, Mob mob) {
        if (goal.removalQueued) {
            return;
        }
        goal.removalQueued = true;
        BrainClock.submit(WorkClass.NEAR_PULSE, () -> {
            goal.removalQueued = false;
            if (goal.active() || mob.isRemoved()) {
                return true;
            }
            Held h = HELD.get(mob);
            if (h != null && h.goal == goal) {
                h.lastFirstRequest = goal.firstRequestTick();
                h.goal = null;
            }
            mob.goalSelector.removeGoal(goal);
            goalsRemoved++;
            return true;
        });
    }

    private static long goalsRemoved;

    /** Brain goals taken off mobs whose order ended (tests). */
    static long goalsRemoved() {
        return goalsRemoved;
    }

    /** Whether the mob may be given an order now. */
    public static boolean accepts(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level) || mob.isRemoved() || !WorldBrain.active(level)) {
            return false;
        }
        return WorldBrainTables.modeOf(mob.getType()) == BrainMode.DIRECTED && !KeptAnimals.isKept(mob);
    }

    /** Gives the order (replacing a current one). False when the mob is refused. */
    public static boolean give(Mob mob, Order order) {
        if (!accepts(mob)) {
            return false;
        }
        long now = mob.level().getGameTime();
        Held h = HELD.get(mob);
        if (h == null || h.goal == null) {
            BrainGoal goal = findGoal(mob);
            if (goal == null) {
                goal = new BrainGoal(mob);
                int priority = WorldBrainTables.entryFor(mob.getType()).flatMap(ModeEntry::brainGoalPriority).orElse(DEFAULT_GOAL_PRIORITY);
                mob.goalSelector.addGoal(priority, goal);
            }
            if (h == null) {
                h = new Held(goal);
                HELD.put(mob, h);
            } else {
                h.goal = goal;
            }
        }
        if (h.goal.active()) {
            h.goal.finish("replaced");
        }
        TraceEntry entry = new TraceEntry(now, order.kind());
        h.trace.add(entry);
        if (h.trace.size() > TRACE_LENGTH) {
            h.trace.remove(0);
        }
        h.goal.assign(order, now, entry);
        scheduleExpiry(h.goal, mob);
        return true;
    }

    /**
     * Makes sure an order that lapses is noticed even when the selector never asks the goal (a panic goal that holds the mob's move
     * flag stops the selector from calling {@code canUse}): one due-time item per ordered goal, on the near pulse class. It closes
     * the order when it is spent (which queues the goal's removal) and waits again when a later expiry replaced the one it was
     * made for. No work for a mob with no order.
     */
    private static void scheduleExpiry(BrainGoal goal, Mob mob) {
        if (goal.expiryItem != null || !(mob.level() instanceof ServerLevel level)) {
            return;
        }
        long wait = Math.max(1L, goal.expireAt() - level.getGameTime());
        BrainClock.WorkItem item = () -> {
            goal.expiryItem = null;
            if (mob.isRemoved() || !goal.active() || !(mob.level() instanceof ServerLevel l)) {
                return true;
            }
            if (l.getGameTime() >= goal.expireAt()) {
                goal.finish("expired");
            } else {
                scheduleExpiry(goal, mob);
            }
            return true;
        };
        goal.expiryItem = item;
        BrainClock.submitAt(WorkClass.NEAR_PULSE, level.getServer().getTickCount() + wait, item);
    }

    /** Ends the mob's current order, if any. */
    public static void cancel(Mob mob) {
        Held h = HELD.get(mob);
        if (h != null && h.goal != null && h.goal.active()) {
            h.goal.finish("cancelled");
            mob.getNavigation().stop();
        }
    }

    /** The mob's current order, or null (an expired one is closed here). */
    public static Order current(Mob mob) {
        Held h = HELD.get(mob);
        if (h == null || h.goal == null || !h.goal.active()) {
            return null;
        }
        h.goal.canUse();
        return h.goal.order;
    }

    /** The mob's brain goal if it has one (a test and command aid). */
    static BrainGoal goalOf(Mob mob) {
        Held h = HELD.get(mob);
        return h == null ? null : h.goal;
    }

    /** The tick the mob's current or last order made its first path request, or -1 (survives the goal's removal). */
    static long firstRequestTickOf(Mob mob) {
        Held h = HELD.get(mob);
        if (h == null) {
            return -1;
        }
        return h.goal != null ? h.goal.firstRequestTick() : h.lastFirstRequest;
    }

    private static BrainGoal findGoal(Mob mob) {
        for (WrappedGoal g : mob.goalSelector.getAvailableGoals()) {
            if (g.getGoal() instanceof BrainGoal b) {
                return b;
            }
        }
        return null;
    }

    /** History lines, oldest first, for {@code /castlelib brain trace}. */
    static List<String> trace(Mob mob) {
        List<String> lines = new ArrayList<>();
        Held h = HELD.get(mob);
        if (h != null) {
            for (TraceEntry e : h.trace) {
                lines.add("tick " + e.tick + " " + e.kind + " " + e.outcome);
            }
        }
        return lines;
    }

    static int heldCount() {
        return HELD.size();
    }

    /** Server stopped: each held goal references its mob, so the weak keys never expire on their own (step triage, item 5). */
    static void clearAll() {
        HELD.clear();
    }

    /** One path-request token per call, up to the per-tick ration for the whole server. */
    static boolean takeRation(ServerLevel level) {
        long t = level.getServer().getTickCount();
        if (t != rationTick) {
            rationTick = t;
            rationUsed = 0;
        }
        if (rationUsed >= PATH_REQUESTS_PER_TICK) {
            return false;
        }
        rationUsed++;
        maxStartsPerTick = Math.max(maxStartsPerTick, rationUsed);
        return true;
    }

    /** Most path requests started in any one tick since the last reset (tests). */
    static int maxStartsPerTick() {
        return maxStartsPerTick;
    }

    static void resetStats() {
        maxStartsPerTick = 0;
    }
}
