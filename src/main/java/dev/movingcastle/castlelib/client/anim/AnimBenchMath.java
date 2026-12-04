package dev.movingcastle.castlelib.client.anim;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Animation batch 0 part E: the arithmetic of the crowd bench, pure (no client class, so the tests run it on the server):
 * the window's statistics, where the crowd stands, where a walker is at tick t, which fixed UUID gets which default skin, and the
 * JSON line one run writes. {@link AnimBench} samples; {@link AnimCrowd} spawns.
 */
public final class AnimBenchMath {
    public static final String STILL = "still", WALK = "walk", WALK_SWING = "walk_swing";
    public static final List<String> MODES = List.of(STILL, WALK, WALK_SWING);
    public static final int MAX_N = 100, DEFAULT_SECONDS = 10, MAX_SECONDS = 20;
    /** Seconds of warm-up before the timed window. */
    public static final double WARMUP_SECONDS = 2.0;

    /** Grid: rows of up to {@link #ROW} players, {@link #SPACING} blocks apart, the first row {@link #FIRST_ROW} blocks out. */
    public static final int ROW = 10;
    public static final double SPACING = 1.5, FIRST_ROW = 4.0;

    /** Walking: a circle of radius {@link #RADIUS} blocks at {@link #WALK_SPEED} blocks per tick (4.3 blocks a second, the player's walk). */
    public static final double RADIUS = 1.0, WALK_SPEED = 0.2157;
    /** A main-hand swing every this many ticks in {@code walk_swing}. */
    public static final int SWING_EVERY = 20;

    /** Every key of the JSON line, in order. */
    public static final List<String> KEYS = List.of("time", "castlelib", "sodium", "iris", "shader_pack", "window", "fps_limit", "n", "mode",
            "taper", "frames", "rig_ms_mean", "rig_ms_p95", "mesh_ms_mean", "rebuilds_mean", "frame_ms_mean", "frame_ms_p95", "posed_mean");

    private AnimBenchMath() {
    }

    // ---- statistics ----

    /** Mean of the first {@code n} values; 0 for an empty window. */
    public static double mean(double[] v, int n) {
        if (n <= 0) return 0;
        double s = 0;
        for (int i = 0; i < n; i++) s += v[i];
        return s / n;
    }

    /** 95th percentile by nearest rank (the value at rank ceil(0.95 n) of the sorted first {@code n}); 0 for an empty window. */
    public static double p95(double[] v, int n) {
        if (n <= 0) return 0;
        double[] s = Arrays.copyOf(v, n);
        Arrays.sort(s);
        int rank = (int) ((95L * n + 99) / 100); // ceil(0.95 n) in integers
        return s[Math.max(1, Math.min(n, rank)) - 1];
    }

    // ---- where the crowd stands ----

    /**
     * Player {@code i} of {@code n} on the grid, as {@code {x, z}} offsets from the viewer, in the viewer's frame:
     * {@code right} is across (positive = the viewer's right), {@code ahead} is along the view. Rows of {@link #ROW}, each centred
     * on the view axis; row r is {@code FIRST_ROW + r * SPACING} ahead. Deterministic.
     */
    public static void grid(int i, int n, double[] out) {
        int row = i / ROW;
        int inRow = Math.min(ROW, n - row * ROW);
        int col = i % ROW;
        out[0] = (col - (inRow - 1) / 2.0) * SPACING;
        out[1] = FIRST_ROW + row * SPACING;
    }

    /** World position of grid cell ({@code right}, {@code ahead}) for a viewer at (vx, vz) facing {@code yawDeg} (game yaw, 0 = south). */
    public static void world(double vx, double vz, double yawDeg, double right, double ahead, double[] out) {
        double r = Math.toRadians(yawDeg);
        double fx = -Math.sin(r), fz = Math.cos(r); // game forward
        double rx = -fz, rz = fx; // the viewer's right (yaw 0 faces +z, right is -x)
        out[0] = vx + fx * ahead + rx * right;
        out[1] = vz + fz * ahead + rz * right;
    }

    /** Where walker {@code i} is at tick {@code t} on its circle of centre ({@code cx}, {@code cz}); fills {x, z, yawDeg}. */
    public static void walk(int i, long t, double cx, double cz, double[] out) {
        double a = i * 0.7 + t * (WALK_SPEED / RADIUS);
        out[0] = cx + RADIUS * Math.cos(a);
        out[1] = cz + RADIUS * Math.sin(a);
        out[2] = Math.toDegrees(a); // direction of travel (-sin a, cos a) is game yaw a: forward = (-sin yaw, cos yaw)
    }

    /** True on the tick walker {@code i} swings in {@code walk_swing}. */
    public static boolean swingNow(int i, long t) {
        return Math.floorMod(t + i, SWING_EVERY) == 0;
    }

    // ---- skins: DefaultPlayerSkin.get(uuid) = DEFAULT_SKINS[floorMod(uuid.hashCode(), 18)], indices 0-8 slim, 9-17 wide ----

    /** The default skin index a UUID gets ({@code DefaultPlayerSkin.get}, 1.21.1). */
    public static int skinIndex(UUID id) {
        return Math.floorMod(id.hashCode(), 18);
    }

    public static boolean slim(UUID id) {
        return skinIndex(id) < 9;
    }

    /**
     * The fixed UUID of crowd member {@code i}: most bits 0 and least bits {@code 18 i + k}, so its hash is that number (below 2^31) and
     * the skin index is {@code k = (i % 2) * 9 + (i / 2) % 9}: slim and wide alternate, every skin of each width in turn, no two equal.
     */
    public static UUID uuid(int i) {
        long k = (i % 2) * 9L + (i / 2) % 9;
        return new UUID(0L, 18L * i + k);
    }

    /** A third of the crowd (every third) wears iron armour. */
    public static boolean armoured(int i) {
        return i % 3 == 0;
    }

    /** Even members hold an iron sword, odd ones an iron pickaxe (a tool). */
    public static boolean sword(int i) {
        return i % 2 == 0;
    }

    /** The negative, unique entity id of member {@code i}. */
    public static int entityId(int i) {
        return -(0x0500_0000 + i);
    }

    // ---- the line ----

    /** What a run measured (milliseconds per frame, counts per frame). */
    public record Result(int frames, double rigMean, double rigP95, double meshMean, double rebuildsMean, double frameMean, double frameP95,
                         double postedMean) {
    }

    /** What the run was on. {@code sodium}, {@code iris} null = not loaded; {@code shaderPack} a String, a Boolean or null. */
    public record Meta(String time, String castlelib, String sodium, String iris, Object shaderPack, int width, int height, int fpsLimit,
                       int n, String mode, float taperOverride) {
    }

    /** The JSON line (one object, no newline) with every key in {@link #KEYS}. */
    public static String jsonLine(Meta m, Result r) {
        JsonObject o = new JsonObject();
        o.addProperty("time", m.time());
        o.addProperty("castlelib", m.castlelib());
        o.add("sodium", m.sodium() == null ? JsonNull.INSTANCE : new JsonPrimitive(m.sodium()));
        o.add("iris", m.iris() == null ? JsonNull.INSTANCE : new JsonPrimitive(m.iris()));
        JsonElement pack = m.shaderPack() instanceof Boolean b ? new JsonPrimitive(b)
                : m.shaderPack() instanceof String s ? new JsonPrimitive(s) : JsonNull.INSTANCE;
        o.add("shader_pack", pack);
        JsonArray w = new JsonArray();
        w.add(m.width());
        w.add(m.height());
        o.add("window", w);
        o.addProperty("fps_limit", m.fpsLimit());
        o.addProperty("n", m.n());
        o.addProperty("mode", m.mode());
        o.add("taper", Float.isNaN(m.taperOverride()) ? new JsonPrimitive("table") : new JsonPrimitive(m.taperOverride()));
        o.addProperty("frames", r.frames());
        o.addProperty("rig_ms_mean", round(r.rigMean()));
        o.addProperty("rig_ms_p95", round(r.rigP95()));
        o.addProperty("mesh_ms_mean", round(r.meshMean()));
        o.addProperty("rebuilds_mean", round(r.rebuildsMean()));
        o.addProperty("frame_ms_mean", round(r.frameMean()));
        o.addProperty("frame_ms_p95", round(r.frameP95()));
        o.addProperty("posed_mean", round(r.postedMean()));
        return o.toString();
    }

    private static double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
