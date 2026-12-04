package dev.movingcastle.castlelib.anim;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The binding rows ("when this, play that", design castle-lib-animation-api "Bindings") and their resolution, pure so tests
 * reach it without a client. A file holds rows {@code {signal | state, arg?, kind?, pose?, view?, clip, group?}} (an array,
 * or an object with a {@code rows} array). The conditions are {@code arg}, {@code kind}, {@code pose}, {@code view};
 * {@code group} is data, not a condition. <b>Specificity</b> = the number of conditions a row names; the most specific
 * matching row wins, at equal specificity the later row ({@code order}: later file, later pack, later in the file).
 * {@link #compile} sorts the rows once into arrays keyed by signal index, so {@link #resolve} walks one short array and
 * allocates nothing.
 */
public final class BindingTable {
    public static final int POSE_ANY = -1;
    public static final int POSE_STANDING = 0, POSE_CROUCHING = 1, POSE_AIRBORNE = 2, POSE_SWIMMING = 3, POSE_RIDING = 4;
    private static final String[] POSE_NAMES = {"standing", "crouching", "airborne", "swimming", "riding"};
    public static final int VIEW_ANY = -1, VIEW_THIRD = 0, VIEW_FIRST = 1;

    /** One row ({@code source} = its file and pack, {@code index} = its 0-based row in that file, for messages). {@code signal} xor {@code state} is set; {@code arg} -1, {@code kind} null, {@code pose}/{@code view} -1 = not named. */
    public record Row(ResourceLocation signal, ResourceLocation state, int arg, String kind, int pose, int view,
                      ResourceLocation clip, String group, int specificity, int order, String source, int index) {
    }

    private static final Row[] NONE = new Row[0];
    private final List<Row> rows;
    private final Row[][] bySignal;
    private final int stateRows;

    private BindingTable(List<Row> rows, Row[][] bySignal, int stateRows) {
        this.rows = rows;
        this.bySignal = bySignal;
        this.stateRows = stateRows;
    }

    public static final BindingTable EMPTY = new BindingTable(List.of(), new Row[0][], 0);

    public static int poseByName(String name) {
        for (int i = 0; i < POSE_NAMES.length; i++) if (POSE_NAMES[i].equals(name)) return i;
        return -2;
    }

    /**
     * Parses one file. A bad row is dropped with one message to {@code warn}; a file that is not an array or a
     * {@code rows} object is refused whole (empty list). {@code firstOrder} is the order of the first row.
     */
    public static List<Row> parseFile(JsonElement json, String source, int firstOrder, Consumer<String> warn) {
        JsonArray arr;
        if (json != null && json.isJsonArray()) arr = json.getAsJsonArray();
        else if (json != null && json.isJsonObject() && json.getAsJsonObject().has("rows") && json.getAsJsonObject().get("rows").isJsonArray()) {
            arr = json.getAsJsonObject().getAsJsonArray("rows");
        } else {
            warn.accept(source + ": not an array of rows or an object with \"rows\"; file ignored");
            return List.of();
        }
        List<Row> out = new ArrayList<>();
        int order = firstOrder;
        for (JsonElement e : arr) {
            try {
                out.add(parseRow(e, order, source, order - firstOrder));
            } catch (RuntimeException ex) {
                warn.accept(source + " row " + (order - firstOrder) + ": " + ex.getMessage() + "; row dropped");
            }
            order++;
        }
        return out;
    }

    static Row parseRow(JsonElement e, int order, String source, int index) {
        if (e == null || !e.isJsonObject()) throw new IllegalArgumentException("not an object");
        JsonObject o = e.getAsJsonObject();
        for (String k : o.keySet()) {
            switch (k) {
                case "signal", "state", "arg", "kind", "pose", "view", "clip", "group" -> {
                }
                default -> {
                    if (!k.startsWith("_")) throw new IllegalArgumentException("unknown field " + k);
                }
            }
        }
        boolean hasSignal = o.has("signal"), hasState = o.has("state");
        if (hasSignal == hasState) throw new IllegalArgumentException("needs exactly one of signal, state");
        ResourceLocation signal = hasSignal ? rl(o, "signal") : null;
        ResourceLocation state = hasState ? rl(o, "state") : null;
        ResourceLocation clip = rl(o, "clip");
        int spec = 0;
        int arg = -1;
        if (o.has("arg")) {
            JsonElement a = o.get("arg");
            if (!a.isJsonPrimitive() || !a.getAsJsonPrimitive().isNumber() || a.getAsDouble() != Math.rint(a.getAsDouble())) throw new IllegalArgumentException("field arg: not an integer");
            arg = a.getAsInt();
            if (arg < 0 || arg > 255) throw new IllegalArgumentException("field arg: " + arg + " outside 0..255");
            spec++;
        }
        String kind = null;
        if (o.has("kind")) {
            kind = str(o, "kind");
            if (kind.isEmpty()) throw new IllegalArgumentException("field kind: empty");
            spec++;
        }
        int pose = POSE_ANY;
        if (o.has("pose")) {
            pose = poseByName(str(o, "pose"));
            if (pose < 0) throw new IllegalArgumentException("field pose: unknown " + o.get("pose"));
            spec++;
        }
        int view = VIEW_ANY;
        if (o.has("view")) {
            String v = str(o, "view");
            view = switch (v) {
                case "first" -> VIEW_FIRST;
                case "third" -> VIEW_THIRD;
                default -> throw new IllegalArgumentException("field view: unknown " + v);
            };
            spec++;
        }
        String group = o.has("group") ? str(o, "group") : null;
        return new Row(signal, state, arg, kind, pose, view, clip, group, spec, order, source, index);
    }

    private static String str(JsonObject o, String f) {
        JsonElement e = o.get(f);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("field " + f + ": not a string");
        return e.getAsString();
    }

    private static ResourceLocation rl(JsonObject o, String f) {
        if (!o.has(f)) throw new IllegalArgumentException("missing field " + f);
        ResourceLocation id = ResourceLocation.tryParse(str(o, f));
        if (id == null) throw new IllegalArgumentException("field " + f + ": bad id " + o.get(f));
        return id;
    }

    /**
     * Compiles the rows against the signal index table ({@code ids} in index order). Rows of an id not in the table are kept
     * (a later table may name it) but not indexed; state rows are kept for batch 1.
     */
    public static BindingTable compile(List<Row> rows, List<ResourceLocation> ids) {
        Map<ResourceLocation, Integer> index = new HashMap<>();
        for (int i = 0; i < ids.size(); i++) index.put(ids.get(i), i);
        List<List<Row>> lists = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) lists.add(new ArrayList<>());
        int state = 0;
        for (Row r : rows) {
            if (r.state() != null) {
                state++;
                continue;
            }
            Integer i = index.get(r.signal());
            if (i != null) lists.get(i).add(r);
        }
        Comparator<Row> best = Comparator.<Row>comparingInt(Row::specificity).thenComparingInt(Row::order).reversed();
        Row[][] by = new Row[ids.size()][];
        for (int i = 0; i < by.length; i++) {
            List<Row> l = lists.get(i);
            l.sort(best);
            by[i] = l.isEmpty() ? NONE : l.toArray(new Row[0]);
        }
        return new BindingTable(List.copyOf(rows), by, state);
    }

    /**
     * The winning row for a signal, or null. {@code kind} is the held item's moveset kind (null = none); {@code view}
     * one of {@code VIEW_FIRST}/{@code VIEW_THIRD}. No allocation.
     */
    public Row resolve(int signalIndex, int arg, int pose, int view, String kind) {
        if (signalIndex < 0 || signalIndex >= bySignal.length) return null;
        Row[] list = bySignal[signalIndex];
        for (Row r : list) {
            if (r.arg() >= 0 && r.arg() != arg) continue;
            if (r.pose() >= 0 && r.pose() != pose) continue;
            if (r.view() >= 0 && r.view() != view) continue;
            if (r.kind() != null && !r.kind().equals(kind)) continue;
            return r;
        }
        return null;
    }

    /** Every parsed row (signal and state rows), in load order. */
    public List<Row> rows() {
        return rows;
    }

    /** State rows kept for batch 1 (nothing polls a state yet). */
    public int stateRows() {
        return stateRows;
    }

    /** Rows indexed under a signal index (tests). */
    public int rowsFor(int signalIndex) {
        return signalIndex >= 0 && signalIndex < bySignal.length ? bySignal[signalIndex].length : 0;
    }
}
