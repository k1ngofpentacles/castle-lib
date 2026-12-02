package dev.movingcastle.castlelib.client.rig;

/**
 * Rig P2: the deformed-mesh cache of one {@link RigCube}, keyed by the entity being drawn ({@link #drawing()}), so two
 * players in different poses do not rebuild every frame. At most {@link #CAPACITY} keys per cube, least recently used
 * evicted; a slot's arrays are allocated once and reused, so a warm cache allocates nothing. Only bent draws reach it
 * (the straight path is vanilla's). {@link #clearAll()} (logout) drops every key of every cube. Pure; render thread only.
 */
public final class RigMeshCache {
    public static final int CAPACITY = 16;
    /** The key used when no entity render is in progress (an item or a screen drawing the model). */
    public static final int NO_ENTITY = Integer.MIN_VALUE;

    private static int drawing = NO_ENTITY;
    private static int epoch;

    private final int movedFloats, normalFloats, paramFloats;
    private final int[] keys = new int[CAPACITY];
    private final long[] used = new long[CAPACITY];
    private final float[][] moved = new float[CAPACITY][];
    private final float[][] normals = new float[CAPACITY][];
    private final float[][] params = new float[CAPACITY][];
    private int size;
    private long clock;
    private int seenEpoch = epoch;
    private boolean hit;

    public RigMeshCache(int movedFloats, int normalFloats, int paramFloats) {
        this.movedFloats = movedFloats;
        this.normalFloats = normalFloats;
        this.paramFloats = paramFloats;
    }

    /** The key of the entity whose model is being drawn ({@link #NO_ENTITY} outside an entity render). */
    public static int drawing() {
        return drawing;
    }

    /** Set by the render hooks: the entity id (third person) or its bitwise complement (first-person hand pass). */
    public static void drawing(int key) {
        drawing = key;
    }

    /** Drops every key of every cache (logout). */
    public static void clearAll() {
        epoch++;
        drawing = NO_ENTITY;
    }

    /**
     * The slot of {@code key}: found ({@link #hit()} true) or taken (the least recently used slot when full;
     * {@link #hit()} false, its contents stale).
     */
    public int slot(int key) {
        if (seenEpoch != epoch) {
            seenEpoch = epoch;
            size = 0;
        }
        long now = ++clock;
        for (int i = 0; i < size; i++) {
            if (keys[i] == key) {
                used[i] = now;
                hit = true;
                return i;
            }
        }
        int s;
        if (size < CAPACITY) {
            s = size++;
        } else {
            s = 0;
            for (int i = 1; i < CAPACITY; i++) {
                if (used[i] < used[s]) s = i;
            }
        }
        if (moved[s] == null) {
            moved[s] = new float[movedFloats];
            normals[s] = new float[normalFloats];
            params[s] = new float[paramFloats];
        }
        keys[s] = key;
        used[s] = now;
        hit = false;
        return s;
    }

    /** True when the last {@link #slot(int)} found its key. */
    public boolean hit() {
        return hit;
    }

    public int size() {
        return seenEpoch == epoch ? size : 0;
    }

    /** True when {@code key} holds a slot (no use is recorded). */
    public boolean holds(int key) {
        if (seenEpoch != epoch) return false;
        for (int i = 0; i < size; i++) {
            if (keys[i] == key) return true;
        }
        return false;
    }

    public float[] moved(int slot) {
        return moved[slot];
    }

    public float[] normals(int slot) {
        return normals[slot];
    }

    public float[] params(int slot) {
        return params[slot];
    }
}
