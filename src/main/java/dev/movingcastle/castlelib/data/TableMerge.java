package dev.movingcastle.castlelib.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import java.util.Map;

/**
 * The merge rule of a patch file in a {@link CastleTable} (our own design), as a pure function.
 * <ul>
 * <li>An object field merges recursively.</li>
 * <li>{@code null} removes the field.</li>
 * <li>An array (or any other value) replaces the target's value.</li>
 * <li>An object {@code {"castlelib:append": [...]}} in place of an array adds those elements to the end of the
 * target's array (or becomes the array when the target has none).</li>
 * <li>The patch's own keys ({@link #PATCH}, {@code neoforge:conditions}) are never copied into the result.</li>
 * </ul>
 */
public final class TableMerge {
    /** Marks a patch file; the value is the id of the entry it changes. */
    public static final String PATCH = "castlelib:patch";
    public static final String APPEND = "castlelib:append";
    public static final String CONDITIONS = "neoforge:conditions";

    private TableMerge() {
    }

    /** A new object: {@code base} with {@code patch} applied. Neither argument is changed. */
    public static JsonObject apply(JsonObject base, JsonObject patch) {
        JsonObject out = base.deepCopy();
        merge(out, patch, true);
        return out;
    }

    /** Removes the keys a decoder must not see: the patch marker and the conditions. */
    public static JsonObject stripKeys(JsonObject entry) {
        JsonObject out = entry.deepCopy();
        out.remove(PATCH);
        out.remove(CONDITIONS);
        return out;
    }

    private static void merge(JsonObject target, JsonObject patch, boolean top) {
        for (Map.Entry<String, JsonElement> e : patch.entrySet()) {
            String key = e.getKey();
            if (top && (key.equals(PATCH) || key.equals(CONDITIONS))) {
                continue;
            }
            JsonElement value = e.getValue();
            if (value == null || value.isJsonNull()) {
                target.remove(key);
            } else if (isAppend(value)) {
                JsonArray add = value.getAsJsonObject().getAsJsonArray(APPEND);
                JsonElement existing = target.get(key);
                JsonArray joined = existing != null && existing.isJsonArray() ? existing.getAsJsonArray() : new JsonArray();
                for (JsonElement el : add) {
                    joined.add(el.deepCopy());
                }
                target.add(key, joined);
            } else if (value.isJsonObject()) {
                JsonElement existing = target.get(key);
                if (existing != null && existing.isJsonObject()) {
                    merge(existing.getAsJsonObject(), value.getAsJsonObject(), false);
                } else {
                    // a fresh object: still resolve nulls and appends inside it
                    JsonObject fresh = new JsonObject();
                    merge(fresh, value.getAsJsonObject(), false);
                    target.add(key, fresh);
                }
            } else {
                target.add(key, value.deepCopy());
            }
        }
    }

    private static boolean isAppend(JsonElement value) {
        if (!value.isJsonObject()) {
            return false;
        }
        JsonObject o = value.getAsJsonObject();
        return o.size() == 1 && o.has(APPEND) && o.get(APPEND).isJsonArray();
    }

    /** Kept for symmetry with {@link JsonNull}: a patch value that removes a field. */
    static boolean removes(JsonElement value) {
        return value == null || value instanceof JsonNull;
    }
}
