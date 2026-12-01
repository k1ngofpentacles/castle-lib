package dev.movingcastle.castlelib.mobcast;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Picks a move of the mob's kit, telegraphs it, runs it. One move per run of the goal. Flags MOVE and LOOK, held only while a move runs (the refill is CastRefillGoal, flagless), so
 * {@code canUse} is true only when a move can actually be picked.
 */
public final class CastKitGoal extends Goal {
    private record Pending(String move, ResourceLocation trigger, long until, int window) {}

    private final Mob mob;
    private final Map<String, Long> cooldownUntil = new HashMap<>();
    @Nullable private Pending pending;
    @Nullable private String queuedMove;
    private long queuedUntil;

    // the running move
    @Nullable private KitMove chosen;
    @Nullable private LivingEntity chosenTarget;
    private int telegraphLeft;
    private boolean telegraphing;
    private boolean done;

    CastKitGoal(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    boolean telegraphPending() {
        return telegraphing;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        LivingEntity target = mob.getTarget();
        long now = mob.level().getGameTime();
        if (target != null && target.isAlive()) {
            Optional<CastingKit> kit = CastKits.kitFor(mob);
            if (kit.isEmpty()) {
                return false;
            }
            KitMove move = takeQueued(kit.get(), target, now);
            if (move == null) {
                move = pick(kit.get(), target, now);
            }
            if (move == null) {
                return false;
            }
            chosen = move;
            chosenTarget = target;
            return true;
        }
        queuedMove = null;
        return false; // the refill after a fight is CastRefillGoal's (no flags, so the mob is free to move)
    }

    @Nullable
    private KitMove takeQueued(CastingKit kit, LivingEntity target, long now) {
        if (queuedMove == null) {
            return null;
        }
        String id = queuedMove;
        queuedMove = null;
        if (now > queuedUntil) {
            return null;
        }
        for (KitMove move : kit.moves()) {
            if (move.id().equals(id) && affordable(move, target, now, false)) {
                return move;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private boolean affordable(KitMove move, LivingEntity target, long now, boolean checkRange) {
        if (cooldownUntil.getOrDefault(move.id(), 0L) > now) {
            return false;
        }
        CastMoveType<MoveSpec> type = (CastMoveType<MoveSpec>) move.spec().type();
        if (!type.canRun(mob, move.spec(), target)) {
            return false;
        }
        int cost = type.costCentivis(mob, move.spec());
        return cost >= 0 && CastBudget.of(mob).canPay(cost);
    }

    @Nullable
    private KitMove pick(CastingKit kit, LivingEntity target, long now) {
        float distance = mob.distanceTo(target);
        float total = 0;
        java.util.List<KitMove> candidates = new java.util.ArrayList<>();
        java.util.List<Float> weights = new java.util.ArrayList<>();
        for (KitMove move : kit.moves()) {
            if (move.weight() <= 0 || distance < move.minRange() || distance > move.maxRange()) {
                continue;
            }
            boolean ok = true;
            for (CastCondition condition : move.when()) {
                if (!condition.test(mob, target)) {
                    ok = false;
                    break;
                }
            }
            if (!ok || !affordable(move, target, now, true)) {
                continue;
            }
            float weight = move.weight() * move.preference().map(tag -> kit.preference().getOrDefault(tag, 1f)).orElse(1f);
            if (weight <= 0) {
                continue;
            }
            candidates.add(move);
            weights.add(weight);
            total += weight;
        }
        if (candidates.isEmpty()) {
            return null;
        }
        float roll = mob.getRandom().nextFloat() * total;
        for (int i = 0; i < candidates.size(); i++) {
            roll -= weights.get(i);
            if (roll < 0) {
                return candidates.get(i);
            }
        }
        return candidates.get(candidates.size() - 1);
    }

    @Override
    public boolean canContinueToUse() {
        if (done) {
            return false;
        }
        return chosenTarget != null && chosenTarget.isAlive();
    }

    @Override
    @SuppressWarnings("unchecked")
    public void start() {
        done = false;
        telegraphing = false;
        if (chosen == null) {
            return;
        }
        CastMoveType<MoveSpec> type = (CastMoveType<MoveSpec>) chosen.spec().type();
        telegraphLeft = chosen.telegraph().orElse(type.telegraphTicks(chosen.spec()));
        if (telegraphLeft > 0) {
            telegraphing = true;
            send(chosen.hand(), type.colour(mob, chosen.spec()), telegraphLeft);
        }
    }

    private void send(CastHand hand, int rgb, int ticks) {
        PacketDistributor.sendToPlayersTrackingEntity(mob, new TelegraphPayload(mob.getId(), hand, rgb, ticks));
    }

    @Override
    @SuppressWarnings("unchecked")
    public void tick() {
        // done: the selector may tick a goal again before canContinueToUse stops it (serverAiStep's alternate-tick pass)
        if (done || chosen == null || chosenTarget == null) {
            return;
        }
        mob.getLookControl().setLookAt(chosenTarget);
        if (telegraphLeft > 0) {
            mob.getNavigation().stop();
            telegraphLeft--;
            if (telegraphLeft > 0) {
                return;
            }
        }
        telegraphing = false;
        KitMove move = chosen;
        LivingEntity target = chosenTarget;
        CastMoveType<MoveSpec> type = (CastMoveType<MoveSpec>) move.spec().type();
        type.run(mob, move.spec(), target, CastBudget.of(mob));
        done = true;
        long now = mob.level().getGameTime();
        CastKits.fire(mob, CastKits.MOVE_DONE);
        if (move.cooldown() > 0) {
            cooldownUntil.put(move.id(), now + move.cooldown());
        }
        move.then().ifPresent(then -> pending = new Pending(then.move(), then.trigger(), now + then.window(), then.window()));
    }

    @Override
    public void stop() {
        if (telegraphing) {
            // the target died or the goal was interrupted: no run, no cost
            telegraphing = false;
            send(chosen != null ? chosen.hand() : CastHand.MAIN, 0, 0);
        }
        chosen = null;
        chosenTarget = null;
        done = false;
    }

    /** Damage during a telegraph: no run, no cost; the cooldown starts (PROVISIONAL(L1-3)). */
    void cancelTelegraph() {
        if (!telegraphing || chosen == null) {
            return;
        }
        telegraphing = false;
        send(chosen.hand(), 0, 0);
        if (MobCastTuning.CANCELLED_TELEGRAPH_STARTS_COOLDOWN && chosen.cooldown() > 0) {
            cooldownUntil.put(chosen.id(), mob.level().getGameTime() + chosen.cooldown());
        }
        done = true;
    }

    void onTrigger(ResourceLocation trigger) {
        Pending open = pending;
        if (open == null) {
            return;
        }
        long now = mob.level().getGameTime();
        if (now > open.until()) {
            pending = null;
            return;
        }
        if (open.trigger().equals(trigger)) {
            pending = null;
            queuedMove = open.move();
            queuedUntil = now + open.window();
        }
    }
}
