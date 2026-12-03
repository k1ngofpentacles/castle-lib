package dev.movingcastle.castlelib.keys.defaults;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The pack's default keys file (lq-212): mapping name to options-style key name. Pure (no client classes) so GameTests
 * can reach it; the client part ({@code client.defaults.PackDefaultKeysClient}) applies a {@link Plan}.
 */
public final class PackDefaultKeys {
    /** What to do with one entry. */
    public enum Action {
        /** Replace the mapping's default key only (a saved binding exists and is kept). */
        SET_DEFAULT,
        /** Replace the default key and the current key (no saved line yet). */
        SET_DEFAULT_AND_CURRENT,
        /** No such mapping is registered: skip with one warning. */
        SKIP_UNKNOWN
    }

    public record Step(String mapping, String keyName, Action action) {
    }

    public record Plan(List<Step> steps) {
        public boolean isEmpty() {
            return steps.isEmpty();
        }
    }

    private PackDefaultKeys() {
    }

    /** Parses the file; any problem is appended to {@code problems} and an empty map returned. Never throws. */
    public static Map<String, String> parse(String json, List<String> problems) {
        Map<String, String> out = new LinkedHashMap<>();
        try {
            if (json == null || json.isBlank()) {
                problems.add("file is empty");
                return out;
            }
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                problems.add("top level is not an object");
                return out;
            }
            JsonObject obj = root.getAsJsonObject();
            JsonElement version = obj.get("version");
            if (version == null || !version.isJsonPrimitive() || !version.getAsJsonPrimitive().isNumber()
                    || version.getAsInt() != 1) {
                problems.add("missing or unsupported version (want 1): " + version);
                return out;
            }
            JsonElement defaults = obj.get("defaults");
            if (defaults == null || !defaults.isJsonObject()) {
                problems.add("missing \"defaults\" object");
                return out;
            }
            for (Map.Entry<String, JsonElement> e : defaults.getAsJsonObject().entrySet()) {
                if (e.getKey().startsWith("_")) {
                    continue;
                }
                JsonElement v = e.getValue();
                if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString()) {
                    problems.add("entry " + e.getKey() + " is not a key name string");
                    continue;
                }
                out.put(e.getKey(), v.getAsString());
            }
        } catch (RuntimeException ex) {
            problems.add("broken JSON: " + ex.getMessage());
            out.clear();
        }
        return out;
    }

    /** Convenience: parse and discard the problems. */
    public static Map<String, String> parse(String json) {
        return parse(json, new ArrayList<>());
    }

    /** Which mapping gets what: {@code registered} are the existing mapping names, {@code saved} those with a saved line. */
    public static Plan plan(Map<String, String> defaults, Set<String> registered, Set<String> saved) {
        List<Step> steps = new ArrayList<>();
        for (Map.Entry<String, String> e : defaults.entrySet()) {
            String name = e.getKey();
            Action a = !registered.contains(name) ? Action.SKIP_UNKNOWN
                    : saved.contains(name) ? Action.SET_DEFAULT : Action.SET_DEFAULT_AND_CURRENT;
            steps.add(new Step(name, e.getValue(), a));
        }
        return new Plan(steps);
    }
}
