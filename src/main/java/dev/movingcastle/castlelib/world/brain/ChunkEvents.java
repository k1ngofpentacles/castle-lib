package dev.movingcastle.castlelib.world.brain;

import java.util.ArrayDeque;

/**
 * The chunk event queue (far-fauna council, point 7): chunk ticket changes, queued and handled on the server thread (the
 * thread of the ticket call is not known, TEST/CODE phase 0 item 2). DECLARED AND UNUSED in phase 1: nothing offers to it and
 * nothing drains it. The entity-unload path (an entity leaving with {@code RemovalReason.UNLOADED_TO_CHUNK}) has its branch
 * point in {@code BrainIndex.onLeave}.
 */
public final class ChunkEvents {
    /** A chunk's ticket level changed from {@code oldLevel} to {@code newLevel}. */
    public record TicketChange(long chunk, int oldLevel, int newLevel) {
    }

    private static final ArrayDeque<TicketChange> QUEUE = new ArrayDeque<>();

    private ChunkEvents() {
    }

    /** Server thread only. */
    public static void offer(TicketChange change) {
        QUEUE.addLast(change);
    }

    /** Server thread only; null when empty. */
    public static TicketChange poll() {
        return QUEUE.pollFirst();
    }

    public static int size() {
        return QUEUE.size();
    }
}
