package dev.movingcastle.castlelib.physiology;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client holder of the consumption band (part 2c1; {@link ConsumeBandPayload}): bits 0-2 the BAC band (0 none, 1 at 0.02,
 * 2 at 0.05, 3 at 0.08, 4 at 0.15), bit 3 ({@link #HANGOVER}) the hangover, and the game tick the band is expected to end.
 * Names no client-only type (the common payload handler reaches it); only ever written on the client. No visuals read it
 * yet: aim and camera sway and the hangover's cues are the chief's look work.
 */
public final class ConsumeBand {
    public static final int HANGOVER = BodyAlcohol.HANGOVER_BIT;
    /** Bit 4: the gut infection of §9.4.1 is in its illness (part 2c2). */
    public static final int ILL = BodyBlood.ILL_BIT;

    private record Entry(byte band, long until) {
    }

    private static volatile int localId = Integer.MIN_VALUE;
    private static volatile byte local;
    private static volatile long localUntil = -1;
    private static final Map<Integer, Entry> OTHERS = new ConcurrentHashMap<>();

    private ConsumeBand() {
    }

    /** The BAC band of a byte (0-4). */
    public static int band(byte b) {
        return b & 0x07;
    }

    public static boolean hangover(byte b) {
        return (b & HANGOVER) != 0;
    }

    public static boolean ill(byte b) {
        return (b & ILL) != 0;
    }

    /** Client: the local player's byte (0 until the server says otherwise). */
    public static byte current() {
        return local;
    }

    /** Client: the game tick the local player's band is expected to end, -1 unknown. */
    public static long currentUntil() {
        return localUntil;
    }

    /** Client: the last byte of any player entity id seen (0 if none). */
    public static byte of(int entityId) {
        if (entityId == localId) {
            return local;
        }
        Entry e = OTHERS.get(entityId);
        return e == null ? 0 : e.band();
    }

    static void receive(int entityId, boolean isLocal, byte value, long until) {
        if (isLocal) {
            localId = entityId;
            local = value;
            localUntil = until;
        } else if (value == 0) {
            OTHERS.remove(entityId);
        } else {
            OTHERS.put(entityId, new Entry(value, until));
        }
    }

    /** Client: forget everything (logout). */
    public static void clear() {
        localId = Integer.MIN_VALUE;
        local = 0;
        localUntil = -1;
        OTHERS.clear();
    }
}
