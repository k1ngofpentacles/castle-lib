package dev.movingcastle.castlelib.cast;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * A kind of cast pose, pure (Gson only). Data file {@code assets/<ns>/rig/cast_kinds/<kind>.json}:
 * {@code {"windup": {"pose": "castlelib:cast/point_windup", "ticks": 4}, "hold": {"pose": "...", "blend": 4},
 * "release": {"pose": "...", "ticks": 5, "hold": 8}}}. Pose ids are kept as strings (the driver resolves them).
 *
 * @param windupTicks  ticks the wind-up pose plays before the hold pose takes over (also its blend in)
 * @param holdBlend    blend in of the hold pose
 * @param releaseTicks blend in of the release pose
 * @param releaseHold  ticks the release pose stays at full weight; its blend out is {@code releaseTicks} (GUESS)
 */
public record CastKind(String windupPose, int windupTicks, String holdPose, int holdBlend,
                       String releasePose, int releaseTicks, int releaseHold) {

    /** Ticks the release phase lasts: blend in, hold, blend out. */
    public int releaseTotal() {
        return releaseTicks + releaseHold + releaseTicks;
    }

    /** Parses a kind file; throws IllegalArgumentException (message names the problem) when it is unusable. */
    public static CastKind parse(JsonElement root) {
        if (root == null || !root.isJsonObject()) throw new IllegalArgumentException("not a JSON object");
        JsonObject o = root.getAsJsonObject();
        JsonObject w = obj(o, "windup");
        JsonObject h = obj(o, "hold");
        JsonObject r = obj(o, "release");
        return new CastKind(str(w, "pose"), Math.max(0, num(w, "ticks")), str(h, "pose"), Math.max(0, num(h, "blend")),
                str(r, "pose"), Math.max(0, num(r, "ticks")), Math.max(0, num(r, "hold")));
    }

    private static JsonObject obj(JsonObject o, String k) {
        if (!o.has(k) || !o.get(k).isJsonObject()) throw new IllegalArgumentException("missing object " + k);
        return o.getAsJsonObject(k);
    }

    private static String str(JsonObject o, String k) {
        if (!o.has(k)) throw new IllegalArgumentException("missing " + k);
        return o.get(k).getAsString();
    }

    private static int num(JsonObject o, String k) {
        if (!o.has(k)) throw new IllegalArgumentException("missing " + k);
        return o.get(k).getAsInt();
    }
}
