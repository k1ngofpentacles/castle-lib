package dev.movingcastle.castlelib.world.brain;

import java.util.EnumSet;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.player.Player;

/**
 * PROVISIONAL(ga): group awareness prototype, part 2. A goal on the {@code TARGET} flag only, added to a mob's {@code targetSelector}
 * at priority 0 the first time a leader's target is shared with it, and taken off again after the window. It holds the target slot
 * (a lower target goal is not asked while it runs, GoalSelector.java:88-92) and puts the shared target on the mob with
 * {@code setTarget}, which fires {@code LivingChangeTargetEvent} so other mods can refuse it. Never uses
 * {@code disableControlFlag(TARGET)}: that would stop a running target goal, and {@code TargetGoal.stop} clears the target.
 * A mob that never gets a share never gets this goal.
 */
public final class GroupTargetHold extends Goal {
    /** The vanilla "may this mob attack that entity" check; sight is the leader's ray, the follower's own sight is judged at the end. */
    private static final TargetingConditions CONDITIONS = TargetingConditions.forCombat().ignoreLineOfSight();
    private static final WeakHashMap<Mob, GroupTargetHold> HOLDS = new WeakHashMap<>();
    private static final WeakHashMap<Mob, Boolean> SET_BY_SHARE = new WeakHashMap<>();
    private static int running;
    private static long shares;

    private final Mob mob;
    private LivingEntity target;
    private boolean pending;
    private boolean live;
    private boolean ended;
    private boolean removalQueued;
    private long startAt;
    private long endAt;
    private int hurtStamp;

    private GroupTargetHold(Mob mob) {
        this.mob = mob;
        this.setFlags(EnumSet.of(Goal.Flag.TARGET));
    }

    /** Whether {@code mob} may take {@code target} as its target: alive, same level, not a creative or spectator player, vanilla's combat check. */
    public static boolean validTarget(Mob mob, @Nullable LivingEntity target) {
        if (target == null || !target.isAlive() || target.level() != mob.level()) {
            return false;
        }
        if (target instanceof Player p && (p.isCreative() || p.isSpectator())) {
            return false;
        }
        return CONDITIONS.test(mob, target);
    }

    /**
     * Follower's range test (world-brain-ga2b brief): vanilla's own range rule with the sight test off. The range is scaled by the
     * target's visibility percent (TargetingConditions.java:77-79), so an invisible target is out of range of a mob that could not
     * have found it itself. Not a copy of the arithmetic: vanilla's class does it.
     */
    private static boolean inFollowRange(Mob mob, LivingEntity target) {
        return TargetingConditions.forCombat().range(mob.getAttributeValue(Attributes.FOLLOW_RANGE)).ignoreLineOfSight().test(mob, target);
    }

    /**
     * Leader's detection test (world-brain-ga2b brief): the same test as a mob's own search (NearestAttackableTargetGoal.java:41),
     * range = its FOLLOW_RANGE with the sight test and the invisibility scaling on (TargetingConditions.java:77-86).
     */
    public static boolean detects(Mob leader, LivingEntity target) {
        return TargetingConditions.forCombat().range(leader.getAttributeValue(Attributes.FOLLOW_RANGE)).test(leader, target);
    }

    /**
     * Shares {@code target} with the mob: it takes it at {@code delay} ticks from now and holds it for {@code window} ticks from now.
     * False when the mob is refused (not a group mob, has a target) or the target is invalid or beyond the mob's own follow range.
     */
    public static boolean give(Mob mob, LivingEntity target, int delay, int window) {
        if (!BrainOrders.acceptsGroup(mob) || !validTarget(mob, target) || !inFollowRange(mob, target)
                || !(mob.level() instanceof ServerLevel level)) {
            return false;
        }
        GroupTargetHold hold = HOLDS.get(mob);
        if (hold == null) {
            hold = new GroupTargetHold(mob);
            HOLDS.put(mob, hold);
            mob.targetSelector.addGoal(0, hold);
        }
        long now = level.getGameTime();
        hold.target = target;
        hold.startAt = now + Math.max(0, delay);
        hold.endAt = now + Math.max(1, window);
        hold.hurtStamp = mob.getLastHurtByMobTimestamp();
        hold.pending = true;
        hold.ended = false;
        shares++;
        if (!hold.removalQueued) {
            hold.removalQueued = true;
            BrainClock.submitAt(WorkClass.NEAR_PULSE, level.getServer().getTickCount() + Math.max(1, window) + 4L, new Removal(hold));
        }
        return true;
    }

    @Override
    public boolean canUse() {
        if (!pending) {
            return false;
        }
        long now = mob.level().getGameTime();
        if (now >= endAt) {
            pending = false;
            return false;
        }
        if (now < startAt) {
            return false;
        }
        if (mob.getTarget() != null || mob.getLastHurtByMobTimestamp() != hurtStamp || !validTarget(mob, target)
                || !inFollowRange(mob, target)) {
            pending = false; // its own target, a hit, or the target went: no share (a priority 0 goal would cut a running target goal)
            return false;
        }
        return true;
    }

    @Override
    public void start() {
        pending = false;
        live = true;
        running++;
        mob.setTarget(target); // never a field write: LivingChangeTargetEvent can refuse it
        if (mob.getTarget() != target) {
            ended = true;
        } else {
            SET_BY_SHARE.put(mob, Boolean.TRUE);
        }
    }

    @Override
    public boolean canContinueToUse() {
        return !ended && mob.level().getGameTime() < endAt && mob.getTarget() == target && validTarget(mob, target)
                && mob.getLastHurtByMobTimestamp() == hurtStamp;
    }

    @Override
    public void stop() {
        if (live) {
            live = false;
            running--;
        }
        if (mob.getTarget() != target) {
            return; // someone else's target now: not ours to clear
        }
        if (mob.getLastHurtByMobTimestamp() != hurtStamp) {
            return; // a hit ended the hold: vanilla's hit reaction decides the target
        }
        boolean windowOver = mob.level().getGameTime() >= endAt;
        if (!windowOver || !(validTarget(mob, target) && mob.getSensing().hasLineOfSight(target) && inFollowRange(mob, target))) {
            mob.setTarget(null);
        }
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return false;
    }

    /** Takes the hold off the selector once its window is over (never inside the selector's own tick). Named class, not a lambda. */
    static final class Removal implements BrainClock.WorkItem {
        private final GroupTargetHold hold;

        Removal(GroupTargetHold hold) {
            this.hold = hold;
        }

        @Override
        public boolean run() {
            Mob mob = hold.mob;
            if (!mob.isRemoved() && hold.live && mob.level().getGameTime() < hold.endAt + 40L) {
                return false; // still running: ask again next tick
            }
            if (hold.live) {
                hold.live = false;
                running--;
            }
            hold.removalQueued = false;
            if (!mob.isRemoved() && hold.pending && mob.level().getGameTime() < hold.endAt) {
                // a share given again while this check was waiting: keep the goal and look again at the new end
                hold.removalQueued = true;
                if (mob.level() instanceof ServerLevel level) {
                    BrainClock.submitAt(WorkClass.NEAR_PULSE, level.getServer().getTickCount() + (hold.endAt - level.getGameTime()) + 4L, this);
                }
                return true;
            }
            hold.pending = false;
            HOLDS.remove(mob);
            mob.targetSelector.removeGoal(hold);
            return true;
        }
    }

    /** Test seam: mobs holding a shared target now. */
    public static int holds() {
        return running;
    }

    /** Test seam: shares given since the last {@link #forget}. */
    public static long shares() {
        return shares;
    }

    /** Test seam: whether the mob's target was put there by a share since the last {@link #forget}. */
    public static boolean setByShare(Mob mob) {
        return SET_BY_SHARE.containsKey(mob);
    }

    /** Test seam: the mob has a hold goal on its target selector. */
    public static boolean hasHold(Mob mob) {
        return HOLDS.containsKey(mob);
    }

    /** Test seam: forgets the counters and the per-mob marks. */
    public static void forget() {
        shares = 0L;
        SET_BY_SHARE.clear();
    }
}
