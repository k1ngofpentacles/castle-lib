package dev.movingcastle.castlelib.combat.dodge;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.Event;

/**
 * Posted on the game bus (server side) when a dodge is accepted (docs/design/castle-lib-combat.md section 5). Informational
 * and not cancelable: the i-frame window is already open and the cooldown stamped. The rig and physiology listen later.
 */
public class DodgeEvent extends Event {
    private final LivingEntity entity;
    private final Vec3 direction;
    private final int iframeTicks;

    private final boolean backstep;

    public DodgeEvent(LivingEntity entity, Vec3 direction, int iframeTicks) {
        this(entity, direction, iframeTicks, false);
    }

    public DodgeEvent(LivingEntity entity, Vec3 direction, int iframeTicks, boolean backstep) {
        this.entity = entity;
        this.direction = direction;
        this.iframeTicks = iframeTicks;
        this.backstep = backstep;
    }

    /** lq-375: true when the request named no direction (none held): a backstep; the direction is then straight back. */
    public boolean isBackstep() {
        return backstep;
    }

    /** The entity that dodged. */
    public LivingEntity getEntity() {
        return entity;
    }

    /** The dodge direction: horizontal (y 0), unit length, world space. */
    public Vec3 getDirection() {
        return direction;
    }

    /** Length of the opened {@code castlelib:dodge} window in ticks (after {@code CombatHooks.iframeScale}). */
    public int getIframeTicks() {
        return iframeTicks;
    }
}
