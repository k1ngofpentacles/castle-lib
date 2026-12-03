package dev.movingcastle.castlelib.client.rig;

/**
 * Rig P2: the deformed-mesh cache of one {@link RigCube}, keyed by the entity being drawn ({@link #drawing()}), so two
 * players in different poses do not rebuild every frame. At most {@link #capacity()} keys per cube ({@link #CAPACITY} for humanoid cubes, set at bake for a skeleton layer), least recently used
 * evicted; a slot's arrays are allocated once and reused, so a warm cache allocates nothing. Only bent draws reach it
 * (the straight path is vanilla's). {@link #clearAll()} (logout) drops every key of every cube. Pure; render thread only.
 */
public final class RigMeshCache {
    /** Humanoid cubes (player and armour layers): measured enough for the bent players in view (bone chain part 3). */
    public static final int CAPACITY = 16;
    /** Bone chain part 3: the default of a skeleton-layer cube, and the clamp both ways (a crowd of one mob type). */
    public static final int SKELETON_CAPACITY = 32, MIN_CAPACITY = 4, MAX_CAPACITY = 64;
    /** The key used when no entity render is in progress (an item or a screen drawing the model). */
    public static final int NO_ENTITY = Integer.MIN_VALUE;

    private static int drawing = NO_ENTITY;
    private static int epoch;

    private final int movedFloats, normalFloats, paramFloats;
    private final int capacity;
    private final int[] keys;
    private final long[] used;
    private final float[][] moved;
    private final float[][] normals;
    private final float[][] params;
    private int size;
    private long clock;
    private int seenEpoch = epoch;
    private boolean hit;

    public RigMeshCache(int movedFloats, int normalFloats, int paramFloats) {
        this(movedFloats, normalFloats, paramFloats, CAPACITY);
    }

    /** {@code capacity} slots, clamped to {@link #MIN_CAPACITY}..{@link #MAX_CAPACITY}; the float arrays stay unallocated until a key uses a slot. */
    public RigMeshCache(int movedFloats, int normalFloats, int paramFloats, int capacity) {
        this.movedFloats = movedFloats;
        this.normalFloats = normalFloats;
        this.paramFloats = paramFloats;
        this.capacity = clampCapacity(capacity);
        keys = new int[this.capacity];
        used = new long[this.capacity];
        moved = new float[this.capacity][];
        normals = new float[this.capacity][];
        params = new float[this.capacity][];
        levels = new int[this.capacity];
        far = new boolean[this.capacity];
    }

    /**
     * Smooth joints part 5: the mesh level (a {@link RigMeshLevels} constant) each slot's arrays were built for, and the
     * entity's lean-or-smooth state (the hysteresis). The level is part of the key in effect: a draw at another level
     * rebuilds the slot once ({@link #level(int, int)} says so), and a fresh slot starts at -1.
     */
    private final int[] levels;
    private final boolean[] far;

    /** Sets slot {@code s} to {@code level}; true when it was built for another (the arrays are stale, rebuild). */
    public boolean level(int s, int level) {
        if (levels[s] == level) return false;
        levels[s] = level;
        return true;
    }

    /** True while slot {@code s} has no state yet (fresh or recycled): the next lean-or-smooth choice is by plain range. */
    public boolean fresh(int s) {
        return levels[s] == -1;
    }

    public boolean far(int s) {
        return far[s];
    }

    public void far(int s, boolean value) {
        far[s] = value;
    }

    public static int clampCapacity(int capacity) {
        return Math.max(MIN_CAPACITY, Math.min(MAX_CAPACITY, capacity));
    }

    public int capacity() {
        return capacity;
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
        if (size < capacity) {
            s = size++;
        } else {
            s = 0;
            for (int i = 1; i < capacity; i++) {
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
        levels[s] = -1;
        far[s] = false;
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
