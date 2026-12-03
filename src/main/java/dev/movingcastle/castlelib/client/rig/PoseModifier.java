package dev.movingcastle.castlelib.client.rig;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.LivingEntity;

/**
 * Rig P4b: a function that adjusts the pose after every pose source and before the self-collision clamp (so the clamp also
 * guards what it adds). Register with {@link PoseModifiers#register}. Runs in third and first person.
 *
 * <p>Convention: a modifier whose states all read 0 returns at once. A modifier that throws three times is dropped.
 */
@FunctionalInterface
public interface PoseModifier {
    void apply(HumanoidModel<?> model, LivingEntity e, PoseView v);
}
