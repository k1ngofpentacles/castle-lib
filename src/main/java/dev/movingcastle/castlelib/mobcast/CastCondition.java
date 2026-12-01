package dev.movingcastle.castlelib.mobcast;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/** A condition on a move. Registry castlelib:cast_condition_type ({@link CastRegistries#CONDITION_TYPES}). */
public interface CastCondition {
    CastConditionType<?> type();

    boolean test(Mob mob, LivingEntity target);
}
