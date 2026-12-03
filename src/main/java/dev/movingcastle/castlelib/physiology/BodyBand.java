package dev.movingcastle.castlelib.physiology;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.neoforged.neoforge.common.NeoForge;

/**
 * The band byte (design §6.1): bits 0-2 the band ({@link #FRESH}, {@link #WORN}, {@link #SPENT}, {@link #SURGE},
 * {@link #CRASH}), bit 3 {@link #COLD}, bit 4 {@link #HOT}. The server sends it on change only; the client half here holds
 * the last value per entity id and posts {@link BodyBandEvent}. This class names no client-only type, so the common payload
 * handler may reach it; its state is only ever written on the client.
 */
public final class BodyBand {
    public static final int FRESH = 0;
    public static final int WORN = 1;
    public static final int SPENT = 2;
    public static final int SURGE = 3;
    public static final int CRASH = 4;
    public static final int BAND_MASK = 0x07;
    public static final int COLD = 0x08;
    public static final int HOT = 0x10;
    /** Part 2d: the crash's tremor runs (cleared early by {@code clear_tremor}: Rosehip Syrup treats the symptom). */
    public static final int TREMOR = 0x20;

    private static volatile int localId = Integer.MIN_VALUE;
    private static volatile byte local = FRESH;
    private static final Map<Integer, Byte> OTHERS = new ConcurrentHashMap<>();
    private static final Map<Integer, Stamp> STAMPS = new ConcurrentHashMap<>();

    /**
     * Rig P4c: one entity's last change, immutable: the band byte before it, the byte now, and {@link System#nanoTime()} at
     * the change (0 when first seen with no change). The pose blend reads it; no client type is named.
     */
    public record Stamp(byte previous, byte current, long changedNanos) {
    }

    /** Client: the entity's last change, or null when the server never told us about it (it reads {@link #FRESH}). */
    public static Stamp stamp(int entityId) {
        return STAMPS.get(entityId);
    }

    /** Client debug (the {@code /castlelib band} command): the same path as a received byte, for the local player. */
    public static void debugSetLocal(int entityId, byte value) {
        receive(entityId, true, value);
    }

    private BodyBand() {
    }

    /** The band of a byte (low three bits). */
    public static int band(byte b) {
        return b & BAND_MASK;
    }

    public static boolean cold(byte b) {
        return (b & COLD) != 0;
    }

    public static boolean hot(byte b) {
        return (b & HOT) != 0;
    }

    public static boolean tremor(byte b) {
        return (b & TREMOR) != 0;
    }

    /** One byte from a band and the two flags. */
    public static byte pack(int band, boolean cold, boolean hot) {
        return (byte) ((band & BAND_MASK) | (cold ? COLD : 0) | (hot ? HOT : 0));
    }

    /** Client: the local player's band byte ({@link #FRESH} until the server says otherwise). */
    public static byte current() {
        return local;
    }

    /** Client: the last band byte of any player entity id seen ({@link #FRESH} if none). */
    public static byte of(int entityId) {
        if (entityId == localId) {
            return local;
        }
        Byte b = OTHERS.get(entityId);
        return b == null ? FRESH : b;
    }

    /** Client: stores a received byte and posts {@link BodyBandEvent} when it changed. */
    static void receive(int entityId, boolean isLocal, byte value) {
        byte old;
        if (isLocal) {
            localId = entityId;
            old = local;
            local = value;
        } else {
            Byte prev = OTHERS.put(entityId, value);
            old = prev == null ? FRESH : prev;
        }
        Stamp last = STAMPS.get(entityId);
        if (old != value) {
            STAMPS.put(entityId, new Stamp(old, value, System.nanoTime()));
        } else if (last == null) {
            STAMPS.put(entityId, new Stamp(value, value, 0L));
        }
        if (old != value) {
            NeoForge.EVENT_BUS.post(new BodyBandEvent(entityId, isLocal, old, value));
        }
    }

    /** Client: forget everything (logout). */
    public static void clear() {
        localId = Integer.MIN_VALUE;
        local = FRESH;
        OTHERS.clear();
        STAMPS.clear();
    }
}
