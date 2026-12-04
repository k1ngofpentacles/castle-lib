package dev.movingcastle.castlelib.anim;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.UseAnim;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The binding rows ("when this, play that", design castle-lib-animation-api "Bindings") and their resolution, pure so tests
 * reach it without a client. A file holds rows {@code {signal | state, arg?, kind?, pose?, view?, clip, group?}} (an array,
 * or an object with a {@code rows} array). The conditions are {@code arg}, {@code kind}, {@code pose}, {@code view};
 * {@code group} is data, not a condition. The body conditions (lq-214 P1) are {@code hand} (main|off, for {@code item} and the using hand; it counts toward specificity when it narrows either),
 * {@code item} (empty, *, id or #tag; lq-344: empty for the fist, * for any held item), {@code other_hand} (the same),
 * {@code using} (true|false), {@code use_anim} (the used
 * item's UseAnim name, implies using), {@code held} / {@code not_held} (lq-378: a hold-signal id; the row plays only while the entity
 * holds that signal / only while it does not; each counts one; both naming the same id is an error; a signal never registered
 * {@code hold} is never held). <b>Specificity</b> = the number of conditions a row names; the most specific
 * matching row wins, at equal specificity the later row ({@code order}: later file, later pack, later in the file).
 * {@link #compile} sorts the rows once into arrays keyed by signal index, so {@link #resolve} walks one short array and
 * allocates nothing.
 */
public final class BindingTable {
    public static final int POSE_ANY = -1;
    public static final int POSE_STANDING = 0, POSE_CROUCHING = 1, POSE_AIRBORNE = 2, POSE_SWIMMING = 3, POSE_RIDING = 4;
    private static final String[] POSE_NAMES = {"standing", "crouching", "airborne", "swimming", "riding"};
    public static final int VIEW_ANY = -1, VIEW_THIRD = 0, VIEW_FIRST = 1;

    /**
     * One row ({@code source} = its file and pack, {@code index} = its 0-based row in that file, for messages). {@code signal} xor
     * {@code state} is set; {@code arg} -1, {@code kind} null, {@code pose}/{@code view} -1 = not named. The body conditions
     * (lq-214 P1): {@code hand} -1 = not named, else {@link BodyView#MAIN}/{@link BodyView#OFF}; {@code item} and {@code otherHand}
     * null = not named; {@code using} -1 = not named, 0 = false, 1 = true; {@code useAnim} null = not named.
     */
    public record Row(ResourceLocation signal, ResourceLocation state, int arg, String kind, int pose, int view,
                      ResourceLocation clip, String group, int specificity, int order, String source, int index,
                      int hand, ItemMatch item, ItemMatch otherHand, int using, UseAnim useAnim,
                      ResourceLocation held, ResourceLocation notHeld) {
        /** True when the row names a condition that reads the body ({@link BodyView}). */
        public boolean needsBody() {
            return item != null || otherHand != null || using >= 0 || useAnim != null || held != null || notHeld != null;
        }
    }

    private static final Row[] NONE = new Row[0];
    private static final ResourceLocation[] NO_IDS = new ResourceLocation[0];
    private final List<Row> rows;
    private final Row[][] bySignal;
    private final ResourceLocation[] stateIds;
    private final Row[][] byState;
    private final int stateRows;

    private BindingTable(List<Row> rows, Row[][] bySignal, ResourceLocation[] stateIds, Row[][] byState, int stateRows) {
        this.rows = rows;
        this.bySignal = bySignal;
        this.stateIds = stateIds;
        this.byState = byState;
        this.stateRows = stateRows;
    }

    public static final BindingTable EMPTY = new BindingTable(List.of(), new Row[0][], NO_IDS, new Row[0][], 0);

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
                final int idx = order - firstOrder;
                out.add(parseRow(e, order, source, idx, msg -> warn.accept(source + " row " + idx + ": " + msg)));
            } catch (RuntimeException ex) {
                warn.accept(source + " row " + (order - firstOrder) + ": " + ex.getMessage() + "; row dropped");
            }
            order++;
        }
        return out;
    }

    static Row parseRow(JsonElement e, int order, String source, int index, Consumer<String> warn) {
        if (e == null || !e.isJsonObject()) throw new IllegalArgumentException("not an object");
        JsonObject o = e.getAsJsonObject();
        for (String k : o.keySet()) {
            switch (k) {
                case "signal", "state", "arg", "kind", "pose", "view", "clip", "group", "hand", "item", "other_hand", "using", "use_anim", "held", "not_held" -> {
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
            if (hasState) throw new IllegalArgumentException("field arg: a state row has no signal argument");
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
        int hand = -1;
        if (o.has("hand")) {
            hand = switch (str(o, "hand")) {
                case "main" -> BodyView.MAIN;
                case "off" -> BodyView.OFF;
                default -> throw new IllegalArgumentException("field hand: unknown " + o.get("hand") + " (main or off)");
            };
        }
        ItemMatch item = null;
        if (o.has("item")) {
            item = ItemMatch.parse(str(o, "item"), true, warn); // lq-344 (castle-lib-anim's fist rows): "empty" allowed
            if (item == null) throw new IllegalArgumentException("field item: bad id " + o.get("item"));
            spec++;
        }
        if (hand >= 0) {
            // hand counts whenever it narrows something: the item's hand, or the using hand (so {using, hand:off} outranks {using})
            if (o.has("item") || o.has("using") || o.has("use_anim")) spec++;
            else warn.accept("field hand: has no effect without item, using or use_anim");
        }
        ItemMatch otherHand = null;
        if (o.has("other_hand")) {
            otherHand = ItemMatch.parse(str(o, "other_hand"), true, warn);
            if (otherHand == null) throw new IllegalArgumentException("field other_hand: bad id " + o.get("other_hand"));
            spec++;
        }
        int using = -1;
        if (o.has("using")) {
            JsonElement u = o.get("using");
            if (u.isJsonPrimitive() && u.getAsJsonPrimitive().isBoolean()) using = u.getAsBoolean() ? 1 : 0;
            else if (u.isJsonPrimitive() && u.getAsJsonPrimitive().isString() && ("true".equals(u.getAsString()) || "false".equals(u.getAsString()))) using = "true".equals(u.getAsString()) ? 1 : 0;
            else throw new IllegalArgumentException("field using: not true or false");
            spec++;
        }
        UseAnim useAnim = null;
        if (o.has("use_anim")) {
            String n = str(o, "use_anim");
            for (UseAnim a : UseAnim.values()) if (a.name().toLowerCase(Locale.ROOT).equals(n)) useAnim = a;
            if (useAnim == null) throw new IllegalArgumentException("field use_anim: unknown " + n);
            if (using == 0) throw new IllegalArgumentException("field use_anim: implies using, but using is false");
            spec++;
        }
        ResourceLocation held = null, notHeld = null;
        if (o.has("held")) {
            held = rl(o, "held"); // the id is stored; the registry index comes at login, after these resources load
            spec++;
        }
        if (o.has("not_held")) {
            notHeld = rl(o, "not_held");
            if (notHeld.equals(held)) throw new IllegalArgumentException("fields held and not_held both name " + held + " (a row cannot need it held and not held)");
            spec++;
        }
        String group = o.has("group") ? str(o, "group") : null;
        return new Row(signal, state, arg, kind, pose, view, clip, group, spec, order, source, index, hand, item, otherHand, using, useAnim, held, notHeld);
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
     * (a later table may name it) but not indexed; state rows are indexed by state id.
     */
    public static BindingTable compile(List<Row> rows, List<ResourceLocation> ids) {
        return compile(rows, ids, null, null);
    }

    /**
     * As {@link #compile(List, List)}, and state rows are indexed by state id (most specific first, then the later order). A state
     * row whose clip is on the tell layer ({@code clipLayer} says; null or a null answer = unknown, accepted) is refused with one
     * message to {@code warn} (null = silent): tells come from the server only.
     */
    public static BindingTable compile(List<Row> rows, List<ResourceLocation> ids, Function<ResourceLocation, AnimClipDef.Layer> clipLayer,
                                       Consumer<String> warn) {
        Map<ResourceLocation, Integer> index = new HashMap<>();
        for (int i = 0; i < ids.size(); i++) index.put(ids.get(i), i);
        List<List<Row>> lists = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) lists.add(new ArrayList<>());
        Map<ResourceLocation, List<Row>> states = new LinkedHashMap<>();
        int state = 0;
        for (Row r : rows) {
            if (r.state() != null) {
                AnimClipDef.Layer layer = clipLayer == null ? null : clipLayer.apply(r.clip());
                if (layer == AnimClipDef.Layer.TELL) {
                    if (warn != null) warn.accept(r.source() + " row " + r.index() + ": " + tellStateMessage(r) + "; row refused");
                    continue;
                }
                state++;
                states.computeIfAbsent(r.state(), k -> new ArrayList<>()).add(r);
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
        ResourceLocation[] sids = states.keySet().toArray(new ResourceLocation[0]);
        Row[][] bs = new Row[sids.length][];
        for (int i = 0; i < sids.length; i++) {
            List<Row> l = states.get(sids[i]);
            l.sort(best);
            bs[i] = l.toArray(new Row[0]);
        }
        return new BindingTable(List.copyOf(rows), by, sids, bs, state);
    }

    private static String tellStateMessage(Row r) {
        return "clip " + r.clip() + " is on the tell layer and state " + r.state() + " cannot start it (tells come from the server only)";
    }

    /**
     * What {@code /castlelib anim lint} lists for state rows, one line each: a state id no source registers, and a clip on the tell
     * layer bound to a state. Pure; {@code clipLayer} may answer null for an unknown clip.
     */
    public static List<String> stateFindings(List<Row> rows, Predicate<ResourceLocation> stateRegistered, Function<ResourceLocation, AnimClipDef.Layer> clipLayer) {
        List<String> out = new ArrayList<>();
        for (Row r : rows) {
            if (r.state() == null) continue;
            String where = "binding " + r.source() + " row " + r.index() + ": ";
            if (!stateRegistered.test(r.state())) out.add(where + "state " + r.state() + " is registered by no source; the row never plays");
            if (clipLayer.apply(r.clip()) == AnimClipDef.Layer.TELL) out.add(where + tellStateMessage(r));
        }
        return out;
    }

    /** True when the table has any state row (the state watcher stays off otherwise). */
    public boolean hasStateRows() {
        return stateRows > 0;
    }

    /** How many state ids have rows. */
    public int stateIdCount() {
        return stateIds.length;
    }

    /** The {@code i}th state id that has rows. */
    public ResourceLocation stateId(int i) {
        return stateIds[i];
    }

    /** The rows of the {@code i}th state id, best first; never null. */
    public Row[] stateRowsAt(int i) {
        return byState[i];
    }

    /**
     * The first row of {@code list} (best first) whose conditions hold, or null; {@code body} may be null (a row that reads the
     * body then never matches). No allocation. {@code arg} is not tested (a state row has none).
     */
    public static Row pick(Row[] list, int pose, int view, String kind, BodyView body) {
        for (Row r : list) if (matches(r, -1, pose, view, kind, body)) return r;
        return null;
    }

    private static boolean matches(Row r, int arg, int pose, int view, String kind, BodyView body) {
        if (r.arg() >= 0 && r.arg() != arg) return false;
        if (r.pose() >= 0 && r.pose() != pose) return false;
        if (r.view() >= 0 && r.view() != view) return false;
        if (r.kind() != null && !r.kind().equals(kind)) return false;
        if (r.needsBody()) {
            if (body == null) return false;
            int hand = r.hand();
            if (r.item() != null && !r.item().matches(body.held(hand == BodyView.OFF ? BodyView.OFF : BodyView.MAIN))) return false;
            if (r.otherHand() != null && !r.otherHand().matches(body.held(hand == BodyView.OFF ? BodyView.MAIN : BodyView.OFF))) return false;
            if (r.using() >= 0 || r.useAnim() != null) {
                int used = body.usedHand();
                boolean isUsing = hand >= 0 ? used == hand : used >= 0;
                if (isUsing != (r.useAnim() != null || r.using() == 1)) return false;
                if (r.useAnim() != null && body.useAnim() != r.useAnim()) return false;
            }
            if (r.held() != null && !body.holds(r.held())) return false;
            if (r.notHeld() != null && body.holds(r.notHeld())) return false;
        }
        return true;
    }

    /**
     * The winning row for a signal, or null. {@code kind} is the held item's moveset kind (null = none); {@code view}
     * one of {@code VIEW_FIRST}/{@code VIEW_THIRD}. No allocation.
     */
    public Row resolve(int signalIndex, int arg, int pose, int view, String kind) {
        return resolve(signalIndex, arg, pose, view, kind, null);
    }

    /** As {@link #resolve(int, int, int, int, String)}, with the body for rows that name {@code hand}, {@code item}, {@code other_hand}, {@code using} or {@code use_anim}. */
    public Row resolve(int signalIndex, int arg, int pose, int view, String kind, BodyView body) {
        if (signalIndex < 0 || signalIndex >= bySignal.length) return null;
        Row[] list = bySignal[signalIndex];
        for (Row r : list) {
            if (matches(r, arg, pose, view, kind, body)) return r;
        }
        return null;
    }

    /** Every parsed row (signal and state rows), in load order. */
    public List<Row> rows() {
        return rows;
    }

    /** State rows indexed by state id (the state watcher polls them); tell-clip rows refused at compile are not counted. */
    public int stateRows() {
        return stateRows;
    }

    /** Rows indexed under a signal index (tests). */
    public int rowsFor(int signalIndex) {
        return signalIndex >= 0 && signalIndex < bySignal.length ? bySignal[signalIndex].length : 0;
    }
}
