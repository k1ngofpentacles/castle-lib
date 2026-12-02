package dev.movingcastle.castlelib.physiology;

import net.neoforged.bus.api.Event;

/**
 * Client side, on the game bus ({@code NeoForge.EVENT_BUS}): a player's band byte changed (design §6.1). The elbows step and
 * the body cues listen here; Castle Lib draws nothing with it yet. Bytes as {@link BodyBand}.
 */
public class BodyBandEvent extends Event {
    private final int entityId;
    private final boolean local;
    private final byte oldBand;
    private final byte newBand;

    public BodyBandEvent(int entityId, boolean local, byte oldBand, byte newBand) {
        this.entityId = entityId;
        this.local = local;
        this.oldBand = oldBand;
        this.newBand = newBand;
    }

    public int getEntityId() {
        return entityId;
    }

    /** Whether the entity is the local player. */
    public boolean isLocal() {
        return local;
    }

    public byte getOldBand() {
        return oldBand;
    }

    public byte getNewBand() {
        return newBand;
    }
}
