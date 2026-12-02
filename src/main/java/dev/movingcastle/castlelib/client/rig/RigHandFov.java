package dev.movingcastle.castlelib.client.rig;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Rig lq-47: the first-person hand-pass field of view, pure (Gson only, no Minecraft classes) so the headless tests reach
 * it. Data: {@code assets/castlelib/rig/first_person.json} {@code {"hand_fov": "vanilla"|"camera", "min": 50, "max": 110}},
 * read with the joint table on every client resource reload ({@link RigJointsReloader}); the runtime half is
 * {@link RigHandFovEvents}.
 *
 * <p>Vanilla draws the hand with its own projection whose FOV starts at a fixed 70 degrees and then takes the death-time
 * shrink and the water/lava factor (GameRenderer.getFov, neoforge-21.1.265 sources :858-880); the world pass starts at
 * the FOV option times the speed modifier and takes the same two factors.
 */
public final class RigHandFov {
    /** GameRenderer.getFov's constant start for the hand pass (:861 {@code double d0 = 70.0}). */
    public static final double VANILLA_HAND_BASE = 70.0;
    public static final String RESOURCE = "/assets/castlelib/rig/first_person.json";

    public enum Policy {
        /** Vanilla's fixed 70 degree hand projection (default): nothing changes. */
        VANILLA,
        /** The hand pass follows this frame's world FOV, clamped to [min, max]. */
        CAMERA
    }

    /** The data file's values. */
    public record Settings(Policy handFov, double min, double max) {
        public static final Settings DEFAULT = new Settings(Policy.VANILLA, 50.0, 110.0);
    }

    private RigHandFov() {
    }

    /**
     * The hand-pass FOV.
     *
     * @param worldFov the camera's FOV without vanilla's death and fluid factors (degrees); NaN = unknown this frame
     * @param eventFov the hand pass's FOV as vanilla computed it ({@code 70 * death * fluid})
     * @return {@code eventFov} for VANILLA (or an unknown world FOV); for CAMERA
     * {@code clamp(worldFov, min, max) * eventFov / 70}: the camera's FOV in place of the 70, vanilla's factors kept as a
     * ratio
     */
    public static double handFov(double worldFov, double eventFov, Policy policy, double min, double max) {
        if (policy != Policy.CAMERA || Double.isNaN(worldFov) || !(eventFov > 0.0)) return eventFov;
        double w = Math.max(min, Math.min(max, worldFov));
        return w * (eventFov / VANILLA_HAND_BASE);
    }

    /** Parses {@code first_person.json}; missing keys take the defaults; throws IllegalArgumentException naming {@code source}. */
    public static Settings parse(JsonElement root, String source) {
        if (root == null || !root.isJsonObject()) throw new IllegalArgumentException(source + ": not a JSON object");
        JsonObject o = root.getAsJsonObject();
        Settings d = Settings.DEFAULT;
        Policy p = d.handFov();
        if (o.has("hand_fov")) {
            String s = o.get("hand_fov").getAsString().toUpperCase(Locale.ROOT);
            try {
                p = Policy.valueOf(s);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(source + ": hand_fov must be vanilla or camera, not " + o.get("hand_fov"));
            }
        }
        double min = o.has("min") ? o.get("min").getAsDouble() : d.min();
        double max = o.has("max") ? o.get("max").getAsDouble() : d.max();
        if (!(min > 0.0) || !(max >= min) || max >= 180.0) {
            throw new IllegalArgumentException(source + ": need 0 < min <= max < 180, got " + min + ", " + max);
        }
        return new Settings(p, min, max);
    }

    /** The file inside the Castle Lib jar. */
    public static Settings loadBundled() {
        try (InputStream in = RigHandFov.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException(RESOURCE + " is missing from the jar");
            try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                return parse(JsonParser.parseReader(r), RESOURCE);
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException("cannot read " + RESOURCE, e);
        }
    }
}
