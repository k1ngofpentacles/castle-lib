package dev.movingcastle.castlelib.world.brain.client;

import dev.movingcastle.castlelib.world.brain.EyeShinePayload;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;

/**
 * lq-333 p2c, client side: the entities whose eyes shine, by entity id, each with the game time its shine ends, and the light limit
 * the server sent (PROVISIONAL(wb-t9)). A plain store with no client class in it: part p2d's render layer asks
 * {@link #shining} for the entity it draws and returns at once while the store is empty. Cleared on logout and level change by
 * {@link EyeShineClientEvents}; an expired id is dropped when it is read.
 */
public final class EyeShineClient {
    private static final Int2LongOpenHashMap UNTIL = new Int2LongOpenHashMap();
    private static volatile int maxLight = 7;

    private EyeShineClient() {
    }

    /** The payload handler (runs on the client's main thread). */
    public static void handle(EyeShinePayload p) {
        if (p.on()) {
            maxLight = p.maxLight();
            for (int id : p.ids()) {
                UNTIL.put(id, p.untilGameTime());
            }
        } else {
            for (int id : p.ids()) {
                UNTIL.remove(id);
            }
        }
    }

    /** Whether this entity's eyes shine at this game time; an ended shine is forgotten. */
    public static boolean shining(int entityId, long gameTime) {
        if (UNTIL.isEmpty()) {
            return false;
        }
        long until = UNTIL.get(entityId);
        if (until == 0L) {
            return false;
        }
        if (gameTime >= until) {
            UNTIL.remove(entityId);
            return false;
        }
        return true;
    }

    /** The most light at the eyes that still shows the shine, as the server sent it. */
    public static int maxLight() {
        return maxLight;
    }

    /** Ids in the store (tests, and the render layer's "nothing to do" check). */
    public static int size() {
        return UNTIL.size();
    }

    public static void clear() {
        UNTIL.clear();
    }
}
