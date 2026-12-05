package dev.movingcastle.castlelib.client.rig;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.rig.anim.AnimBodyView;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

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
    public record Settings(Policy handFov, double min, double max, BodyFov body, AnimBodyView.HumanField human,
                           Map<String, Placement> placements, List<String> skipped, Map<String, Grip> grips) {
        /** PROVISIONAL(fp-body-fov): the default policy is BODY with the placeholder numbers. */
        public static final Settings DEFAULT = new Settings(Policy.BODY, 50.0, 110.0, BodyFov.PLACEHOLDER, AnimBodyView.HumanField.PLACEHOLDER);

        public Settings(Policy handFov, double min, double max) {
            this(handFov, min, max, BodyFov.PLACEHOLDER, AnimBodyView.HumanField.PLACEHOLDER);
        }

        public Settings(Policy handFov, double min, double max, BodyFov body, AnimBodyView.HumanField human) {
            this(handFov, min, max, body, human, Map.of(), List.of(), Map.of());
        }

        public Settings(Policy handFov, double min, double max, BodyFov body, AnimBodyView.HumanField human,
                        Map<String, Placement> placements, List<String> skipped) {
            this(handFov, min, max, body, human, placements, skipped, Map.of());
        }

        /** lq-406b: the {@code default} grip, or {@link Grip#ZERO} when the file has none. */
        public Grip defaultGrip() {
            return grips.getOrDefault(GRIP_DEFAULT, Grip.ZERO);
        }

        /** The numbers the lint and the tip conversion read ({@link AnimBodyView#configure}). */
        public AnimBodyView.Config config() {
            return new AnimBodyView.Config(body.natural(), body.share(), min, max, human);
        }
    }

    /**
     * lq-379, PROVISIONAL(fp-body-fov): where the casting hand is shown on the player's own screen with the {@code c80} own body
     * view, in the cast-refresh sketch's own terms ({@code K.on_screen}, gen/core.py:366): {@code right} (positive toward the
     * hand's own side) and {@code down}, halves of the picture's width and height from its middle; {@code depth} model pixels
     * (1/16 block) ahead of the eye.
     */
    public record Placement(double right, double down, double depth) {
    }

    /**
     * lq-406b, PROVISIONAL(c80-grip): where the own hand sits on a held item with the {@code c80} own body view, as an offset from the
     * item's first-person anchor (the frame vanilla draws the item in, after its arm transform), view axes, model pixels (1/16 block):
     * {@code right} positive toward the hand's own side, {@code down}, {@code depth} ahead; {@code roll} degrees about the view's
     * depth axis (mirrored for the left hand). All zero is vanilla's empty-hand rest place.
     *
     * <p>PROVISIONAL(c80-hand-frame) (lq-406 G1a, USER decisions.md:809): the grip is the ARM's pose; the held item is composed off the
     * arm's hand frame ({@link RigHold}), so an entry no longer moves the item (lq-406d's {@code item_*} fields are retired).
     */
    public record Grip(double right, double down, double depth, double roll, double yaw, double pitch) {
        public static final Grip ZERO = new Grip(0, 0, 0, 0);

        /** PROVISIONAL(shield-block-pose) (lq-406 G3b): {@code yaw} and {@code pitch} default 0 (view up and right axes, before the roll). */
        public Grip(double right, double down, double depth, double roll) {
            this(right, down, depth, roll, 0, 0);
        }
    }

    /** lq-406d's {@code c_grip} keys that moved the item, retired by USER decisions.md:809; a file that still has one is warned about and the key ignored. */
    public static final String[] GRIP_RETIRED_KEYS = {"item_right", "item_down", "item_depth", "item_roll"};

    /** The {@code c_grip} key for any item no other entry matches. */
    public static final String GRIP_DEFAULT = "default";
    /** The {@code c_grip} key for a Thaumaturge wand ({@code ItemWand}), the casting focus the pack uses. */
    public static final String GRIP_WAND = "kind:wand";
    /**
     * PROVISIONAL(c80-hand-frame) (lq-406 G3): the arm's pose for a hand that holds a blocking shield ({@code ShieldFace.holdsBlocking}), whatever the
     * item; beats every other entry while that hand blocks.
     */
    public static final String GRIP_USE_BLOCK = "use:block";
    /** {@code c_grip} keys: {@code default}, {@code kind:wand}, {@code use:block}, {@code item:<id>}, {@code tag:<id>}. */
    public static final String[] GRIP_PREFIXES = {"item:", "tag:"};

    /** The keys {@code c_place} accepts start with one of these. */
    public static final String[] C_PLACE_PREFIXES = {"cast:", "strike:"};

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
        Map<String, Placement> placements = new HashMap<>();
        List<String> skipped = new ArrayList<>();
        if (o.has("c_place")) {
            if (!o.get("c_place").isJsonObject()) throw new IllegalArgumentException(source + ": c_place must be an object");
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("c_place").entrySet()) {
                String key = e.getKey();
                String bad = badPlacement(key, e.getValue());
                if (bad != null) {
                    skipped.add("c_place[" + key + "] skipped: " + bad);
                    continue;
                }
                JsonObject v = e.getValue().getAsJsonObject();
                placements.put(key, new Placement(v.get("right").getAsDouble(), v.get("down").getAsDouble(), v.get("depth").getAsDouble()));
            }
        }
        Map<String, Grip> grips = new java.util.LinkedHashMap<>();
        if (o.has("c_grip")) {
            if (!o.get("c_grip").isJsonObject()) throw new IllegalArgumentException(source + ": c_grip must be an object");
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("c_grip").entrySet()) {
                String key = e.getKey();
                String bad = badGrip(key, e.getValue());
                if (bad != null) {
                    skipped.add("c_grip[" + key + "] skipped: " + bad);
                    continue;
                }
                JsonObject v = e.getValue().getAsJsonObject();
                grips.put(key, new Grip(v.get("right").getAsDouble(), v.get("down").getAsDouble(), v.get("depth").getAsDouble(),
                        v.has("roll") ? v.get("roll").getAsDouble() : 0.0,
                        v.has("yaw") ? v.get("yaw").getAsDouble() : 0.0, v.has("pitch") ? v.get("pitch").getAsDouble() : 0.0));
                for (String retired : GRIP_RETIRED_KEYS) {
                    if (v.has(retired)) skipped.add("c_grip[" + key + "] " + retired + " ignored: the item no longer has a move of its own, it is held by the hand (USER decisions.md:809)");
                }
            }
        }
        return new Settings(p, min, max, body, human, Map.copyOf(placements), List.copyOf(skipped), java.util.Collections.unmodifiableMap(grips));
    }

    /** Why a {@code c_grip} entry is unusable, or null when it is fine. */
    private static String badGrip(String key, JsonElement value) {
        boolean known = key.equals(GRIP_DEFAULT) || key.equals(GRIP_WAND) || key.equals(GRIP_USE_BLOCK);
        for (String prefix : GRIP_PREFIXES) known |= key.startsWith(prefix) && key.length() > prefix.length();
        if (!known) return "the key must be default, kind:wand, use:block, item:<id> or tag:<id>";
        if (!value.isJsonObject()) return "not an object {right, down, depth, roll}";
        JsonObject v = value.getAsJsonObject();
        for (String k : new String[] {"right", "down", "depth", "roll", "yaw", "pitch"}) {
            JsonElement n = v.get(k);
            if (n == null && (k.equals("roll") || k.equals("yaw") || k.equals("pitch"))) continue;
            if (n == null || !n.isJsonPrimitive() || !n.getAsJsonPrimitive().isNumber()) return k + " is missing or not a number";
            double d = n.getAsDouble();
            if (Double.isNaN(d) || Double.isInfinite(d)) return k + " is not finite";
        }
        for (String k : new String[] {"right", "down", "depth"}) {
            if (Math.abs(v.get(k).getAsDouble()) > 16.0) return k + " is model pixels from the item anchor, within -16 to 16";
        }
        if (v.has("roll") && Math.abs(v.get("roll").getAsDouble()) > 90.0) return "roll is degrees, within -90 to 90";
        // PROVISIONAL(shield-block-pose) (lq-406 G3b): yaw about the view's up axis and pitch about its right axis, degrees, before the roll
        if (v.has("yaw") && Math.abs(v.get("yaw").getAsDouble()) > 180.0) return "yaw is degrees, within -180 to 180";
        if (v.has("pitch") && Math.abs(v.get("pitch").getAsDouble()) > 180.0) return "pitch is degrees, within -180 to 180";
        return null;
    }

    /** Why a {@code c_place} entry is unusable, or null when it is fine. */
    private static String badPlacement(String key, JsonElement value) {
        boolean known = false;
        for (String prefix : C_PLACE_PREFIXES) known |= key.startsWith(prefix) && key.length() > prefix.length();
        if (!known) return "the key must start with cast: or strike: and name a kind or variant";
        if (!value.isJsonObject()) return "not an object {right, down, depth}";
        JsonObject v = value.getAsJsonObject();
        for (String k : new String[] {"right", "down", "depth"}) {
            JsonElement n = v.get(k);
            if (n == null || !n.isJsonPrimitive() || !n.getAsJsonPrimitive().isNumber()) return k + " is missing or not a number";
            double d = n.getAsDouble();
            if (Double.isNaN(d) || Double.isInfinite(d)) return k + " is not finite";
        }
        double right = v.get("right").getAsDouble(), down = v.get("down").getAsDouble(), depth = v.get("depth").getAsDouble();
        if (Math.abs(right) > 2.0 || Math.abs(down) > 2.0) return "right and down are halves of the picture, within -2 to 2";
        if (!(depth >= 2.0) || depth > 64.0) return "depth is model pixels ahead of the eye, 2 to 64";
        return null;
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
