package dev.movingcastle.castlelib.client.anim;

import net.neoforged.bus.api.Event;

/**
 * Client side, game bus (lq-344 S3a): the server refused this player's strike click (a {@code StrikeEvent.Start} cancel, a
 * stun or stagger state, a strike already pending). S3b's own clip cuts on it and its side counter resyncs to
 * {@link #getNextSide()}: the side bit the server's next queued strike will carry.
 */
public final class StrikeRefusedEvent extends Event {
    private final int nextSide;

    public StrikeRefusedEvent(int nextSide) {
        this.nextSide = nextSide;
    }

    public int getNextSide() {
        return nextSide;
    }
}
