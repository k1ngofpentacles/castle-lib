package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigPoseDef;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;

/**
 * Rig P4b: what a {@link PoseModifier} sees: state reads and pose writes over the live {@link RigPoseEvent}. One instance is
 * reused per call depth; do not keep it. Sides are {@code right}, {@code left}, {@code both} (or null / center for neck and
 * waist) and {@code main} / {@code off} by the entity's main arm. Writes are clamped per axis to {@code joints.json} as the
 * event does (only what Castle Lib adds is clamped).
 */
public final class PoseView {
    private RigPoseEvent event;

    PoseView() {
    }

    void bind(RigPoseEvent e) {
        this.event = e;
    }

    public float state(ResourceLocation id) {
        return PoseStates.value(id, event.entity(), event.partialTick());
    }

    public float ageInTicks() {
        return event.entity().tickCount + event.partialTick();
    }

    public float partialTick() {
        return event.partialTick();
    }

    public boolean firstPerson() {
        return event.firstPerson();
    }

    public HumanoidArm mainArm() {
        return event.entity().getMainArm();
    }

    public LivingEntity entity() {
        return event.entity();
    }

    public PoseView set(String joint, String axis, String side, double deg) {
        event.set(joint, axis, resolve(side), deg);
        return this;
    }

    public PoseView add(String joint, String axis, String side, double deg) {
        event.add(joint, axis, resolve(side), deg);
        return this;
    }

    private String resolve(String side) {
        return RigPoseDef.resolveSide(side, mainArm() == HumanoidArm.LEFT);
    }
}
