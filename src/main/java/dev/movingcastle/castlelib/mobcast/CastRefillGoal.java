package dev.movingcastle.castlelib.mobcast;

import java.util.EnumSet;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

/**
 * Refills the hidden vis budget by the wand refine rule. No flags, so it never blocks movement or other goals. It runs
 * while the mob has a target, and for {@link MobCastTuning#REFILL_AFTER_TARGET_TICKS} after it lost one, while the
 * budget is below capacity. Without a recent target {@code canUse} returns before the attachment is read (idle costs
 * nothing).
 */
public final class CastRefillGoal extends Goal {
    private final Mob mob;
    private long lastTargetTick = Long.MIN_VALUE / 2;
    private int tickCount;

    CastRefillGoal(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.noneOf(Flag.class));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    private boolean recent() {
        LivingEntity target = mob.getTarget();
        long now = mob.level().getGameTime();
        if (target != null && target.isAlive()) {
            lastTargetTick = now;
            return true;
        }
        return now - lastTargetTick <= MobCastTuning.REFILL_AFTER_TARGET_TICKS;
    }

    private boolean belowCapacity() {
        CastBudget budget = CastBudget.of(mob);
        return budget.stored() < budget.capacity();
    }

    @Override
    public boolean canUse() {
        return recent() && belowCapacity();
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public void start() {
        tickCount = 0;
    }

    @Override
    public void tick() {
        tickCount++;
        if (tickCount % MobCastTuning.REFILL_EVERY_TICKS == 0) {
            CastBudget.refill(mob);
        }
    }
}
