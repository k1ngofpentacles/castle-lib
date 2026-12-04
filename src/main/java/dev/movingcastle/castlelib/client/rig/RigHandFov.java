package dev.movingcastle.castlelib.client.rig;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.rig.anim.AnimBodyView;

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
        /** Vanilla's fixed 70 degree hand projection: nothing changes. */
        VANILLA,
        /** The hand pass follows this frame's world FOV, clamped to [min, max]. */
        CAMERA,
        /**
         * lq-214 P2c (default): the body's own field of view, a mapping of the player's FOV option towards a natural human
         * FOV ({@link #bodyFov}). USER decisions.md:736.
         */
        BODY
    }

    /**
     * The body-FOV mapping's numbers: {@code bodyFov = clamp(p + share * (natural - p), min, max)}. {@code tag} and
     * {@code source} are the data file's provenance (GUESS until the Fable audit sources them).
     */
    public record BodyFov(double natural, double share, String tag, String source) {
        /** PROVISIONAL(fp-body-fov): natural 70, share 1 is vanilla's fixed 70 (the body looks exactly as before) until the audit's numbers. */
        public static final BodyFov PLACEHOLDER = new BodyFov(70.0, 1.0, "GUESS", "placeholder: vanilla's fixed 70 (PROVISIONAL(fp-body-fov))");
    }

    /** The data file's values. */
    public record Settings(Policy handFov, double min, double max, BodyFov body, AnimBodyView.HumanField human) {
        /** PROVISIONAL(fp-body-fov): the default policy is BODY with the placeholder numbers. */
        public static final Settings DEFAULT = new Settings(Policy.BODY, 50.0, 110.0, BodyFov.PLACEHOLDER, AnimBodyView.HumanField.PLACEHOLDER);

        public Settings(Policy handFov, double min, double max) {
            this(handFov, min, max, BodyFov.PLACEHOLDER, AnimBodyView.HumanField.PLACEHOLDER);
        }

        /** The numbers the lint and the tip conversion read ({@link AnimBodyView#configure}). */
        public AnimBodyView.Config config() {
            return new AnimBodyView.Config(body.natural(), body.share(), min, max, human);
        }
    }

    private RigHandFov() {
    }

    /**
     * lq-214 P2c, the body's own FOV (pure). {@code clamp(option + share * (natural - option), min, max)}, times vanilla's death and
     * fluid factor as the hand pass has it ({@code eventFov / 70}). {@code share} 0 gives the camera rule (the option itself),
     * {@code natural} 70 with {@code share} 1 gives vanilla's fixed 70. PROVISIONAL(fp-body-fov): the numbers.
     *
     * @param option   the player's FOV option (not the sprint or effect modifier), degrees
     * @param eventFov the hand pass's FOV as vanilla computed it ({@code 70 * death * fluid}); not above 0 returns it unchanged
     */
    public static double bodyFov(double option, double eventFov, double natural, double share, double min, double max) {
        if (!(eventFov > 0.0) || Double.isNaN(option)) return eventFov;
        return AnimBodyView.mix(option, natural, share, min, max) * (eventFov / VANILLA_HAND_BASE);
    }

    /** The body FOV for {@code option} before the death and fluid factor, degrees (the value {@code RigPose.bodyFov()} reports). */
    public static double bodyFov(double option, BodyFov b, double min, double max) {
        return bodyFov(option, VANILLA_HAND_BASE, b.natural(), b.share(), min, max);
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
                throw new IllegalArgumentException(source + ": hand_fov must be vanilla, camera or body, not " + o.get("hand_fov"));
            }
        }
        BodyFov body = d.body();
        if (o.has("body_fov")) {
            if (!o.get("body_fov").isJsonObject()) throw new IllegalArgumentException(source + ": body_fov must be an object");
            JsonObject b = o.getAsJsonObject("body_fov");
            double natural = number(b, "natural", body.natural(), "body_fov", source);
            double share = number(b, "share", body.share(), "body_fov", source);
            if (!(natural > 0.0) || natural >= 180.0) throw new IllegalArgumentException(source + ": body_fov.natural must be above 0 and below 180, got " + natural);
            if (!(share >= 0.0) || share > 1.0) throw new IllegalArgumentException(source + ": body_fov.share must be 0 to 1, got " + share);
            body = new BodyFov(natural, share, text(b, "tag", body.tag(), "body_fov", source), text(b, "source", body.source(), "body_fov", source));
        }
        double min = o.has("min") ? o.get("min").getAsDouble() : d.min();
        double max = o.has("max") ? o.get("max").getAsDouble() : d.max();
        if (!(min > 0.0) || !(max >= min) || max >= 180.0) {
            throw new IllegalArgumentException(source + ": need 0 < min <= max < 180, got " + min + ", " + max);
        }
        AnimBodyView.HumanField human = d.human();
        if (o.has("human_field")) {
            if (!o.get("human_field").isJsonObject()) throw new IllegalArgumentException(source + ": human_field must be an object");
            JsonObject h = o.getAsJsonObject("human_field");
            double up = number(h, "up", human.up(), "human_field", source), down = number(h, "down", human.down(), "human_field", source);
            double side = number(h, "side", human.side(), "human_field", source);
            if (!(up > 0.0) || up > 90.0 || !(down > 0.0) || down > 90.0 || !(side > 0.0) || side > 180.0) {
                throw new IllegalArgumentException(source + ": human_field up and down need 0 to 90, side 0 to 180, got " + up + ", " + down + ", " + side);
            }
            human = new AnimBodyView.HumanField(up, down, side, text(h, "tag", human.tag(), "human_field", source), text(h, "source", human.source(), "human_field", source));
        }
        return new Settings(p, min, max, body, human);
    }

    private static double number(JsonObject o, String key, double fallback, String section, String source) {
        if (!o.has(key)) return fallback;
        JsonElement e = o.get(key);
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException(source + ": " + section + "." + key + " must be a number, not " + e);
        double v = e.getAsDouble();
        if (Double.isNaN(v) || Double.isInfinite(v)) throw new IllegalArgumentException(source + ": " + section + "." + key + " must be finite");
        return v;
    }

    private static String text(JsonObject o, String key, String fallback, String section, String source) {
        if (!o.has(key)) return fallback;
        JsonElement e = o.get(key);
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) throw new IllegalArgumentException(source + ": " + section + "." + key + " must be a string, not " + e);
        return e.getAsString();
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
