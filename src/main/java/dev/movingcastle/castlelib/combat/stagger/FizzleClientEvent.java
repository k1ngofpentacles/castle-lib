package dev.movingcastle.castlelib.combat.stagger;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.Event;

/**
 * Posted on the game bus on the CLIENT when the {@code castlelib:fizzle} payload arrives: the entity's cast fizzled.
 * The fizzle look and sound (a Fable look round) listen to this; Castle Lib itself draws nothing and plays nothing.
 * Common code on purpose (no client classes): it carries the client level and the entity id.
 */
public class FizzleClientEvent extends Event {
    private final Level level;
    private final int entityId;
    private final InteractionHand hand;

    public FizzleClientEvent(Level level, int entityId, InteractionHand hand) {
        this.level = level;
        this.entityId = entityId;
        this.hand = hand;
    }

    /** The client level the payload arrived in. */
    public Level getLevel() {
        return level;
    }

    public int getEntityId() {
        return entityId;
    }

    /** The caster, or null when it is not loaded on this client. */
    public Entity getEntity() {
        return level.getEntity(entityId);
    }

    public InteractionHand getHand() {
        return hand;
    }
}
