package dev.movingcastle.castlelib.cast;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * One spell-to-kind file, pure: {@code assets/<ns>/rig/casts/<name>.json} {@code {"match": [ids], "kind": "point"}}.
 * An id is a spell part id (any node of the focus's spell tree, e.g. {@code thaumicconcilium:flurry}) or a focus item id.
 * The kind is an id in the {@code cast_kinds} directory; a bare name means {@code castlelib:<name>}.
 */
public record CastMatch(Set<String> ids, String kind) {

    public static CastMatch parse(JsonElement root) {
        if (root == null || !root.isJsonObject()) throw new IllegalArgumentException("not a JSON object");
        JsonObject o = root.getAsJsonObject();
        if (!o.has("kind")) throw new IllegalArgumentException("missing kind");
        if (!o.has("match") || !o.get("match").isJsonArray()) throw new IllegalArgumentException("missing match list");
        Set<String> ids = new HashSet<>();
        JsonArray a = o.getAsJsonArray("match");
        for (JsonElement e : a) ids.add(e.getAsString());
        if (ids.isEmpty()) throw new IllegalArgumentException("empty match list");
        return new CastMatch(Set.copyOf(ids), o.get("kind").getAsString());
    }

    /** True when any of the given ids (a focus's part ids and item id) is listed. */
    public boolean matches(Collection<String> candidates) {
        for (String c : candidates) {
            if (ids.contains(c)) return true;
        }
        return false;
    }
}
