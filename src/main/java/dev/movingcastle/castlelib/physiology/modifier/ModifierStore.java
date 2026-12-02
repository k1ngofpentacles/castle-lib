package dev.movingcastle.castlelib.physiology.modifier;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.movingcastle.castlelib.CastleLib;
import net.minecraft.resources.ResourceLocation;

/**
 * One player's modifier sources and their compiled values (saved in the body attachment under {@code modifiers}). The
 * compiled array (one value per stat index, every source combined, then clamped once) is rebuilt on a change only: a
 * {@code put}/{@code remove}, a timed source starting or ending (checked lazily at the next read), the stat table of a new
 * server, or a death/login/sleep shift. Reads are array reads. Timed sources keep their saved window in server ticks and
 * are dropped once the body has committed past their end ({@link #prune}), so the body's clocks can still integrate them.
 * Mutable, server thread only. Used by {@link BodyModifiers} and the physiology core; other mods use {@link BodyModifiers}.
 */
public final class ModifierStore {
    private static final Logger LOG = LogUtils.getLogger();
    /** A source with no expiry. */
    public static final long NO_EXPIRY = Long.MAX_VALUE;
    /** One WARN per source and stat (timed restorative sources share one key). */
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();
    /** The warning lines, newest last (bounded; tests read them). */
    static final List<String> WARNINGS = new CopyOnWriteArrayList<>();
    private static final String TIMED_PREFIX = "timed/";

    /** One source. {@code from}/{@code until} are server ticks; a permanent source has {@code until = NO_EXPIRY}. */
    public static final class Source {
        final ResourceLocation id;
        final Scope scope;
        final List<RowAtDegree> rows;
        long from;
        long until;
        /** Resolved against {@link #resolvedFor}: stat index and amount per accepted row. */
        BodyStats.Table resolvedFor;
        int[] idx = new int[0];
        double[] amount = new double[0];

        Source(ResourceLocation id, Scope scope, List<RowAtDegree> rows, long from, long until) {
            this.id = id;
            this.scope = scope;
            this.rows = List.copyOf(rows);
            this.from = from;
            this.until = until;
        }

        Source copy() {
            return new Source(id, scope, rows, from, until);
        }

        public ResourceLocation id() {
            return id;
        }

        public Scope scope() {
            return scope;
        }

        public List<RowAtDegree> rows() {
            return rows;
        }

        public long from() {
            return from;
        }

        public long until() {
            return until;
        }

        boolean timed() {
            return until != NO_EXPIRY;
        }

        boolean covers(long t) {
            return until == NO_EXPIRY || (from <= t && t < until);
        }

        boolean on(int stat) {
            for (int i : idx) {
                if (i == stat) {
                    return true;
                }
            }
            return false;
        }

        String warnKey() {
            return id.getNamespace().equals(CastleLib.MODID) && id.getPath().startsWith(TIMED_PREFIX)
                    ? CastleLib.MODID + ":timed" : id.toString();
        }

        static final Codec<Source> CODEC = RecordCodecBuilder.create(i -> i.group(
                ResourceLocation.CODEC.fieldOf("id").forGetter(Source::id),
                Scope.CODEC.fieldOf("scope").forGetter(Source::scope),
                RowAtDegree.CODEC.listOf().fieldOf("rows").forGetter(Source::rows),
                Codec.LONG.optionalFieldOf("from", Long.MIN_VALUE).forGetter(Source::from),
                Codec.LONG.optionalFieldOf("until", NO_EXPIRY).forGetter(Source::until)
        ).apply(i, Source::new));
    }

    public static final Codec<ModifierStore> CODEC = Source.CODEC.listOf().xmap(list -> {
        ModifierStore s = new ModifierStore();
        for (Source src : list) {
            s.sources.add(src);
        }
        return s;
    }, s -> List.copyOf(s.sources));

    private final List<Source> sources = new ArrayList<>();
    private BodyStats.Table table;
    private double[] values = new double[0];
    /** Compile again at a read at or after this tick (a timed source starts or ends). */
    private long nextChange = NO_EXPIRY;
    private boolean dirty = true;
    /** Compiles so far (tests: a read never compiles). */
    private int compiles;

    // ---- reads ----

    /** The compiled value of stat {@code idx} at {@code now}; recompiles first only when something changed. No allocation. */
    public double value(BodyStats.Table t, int idx, long now) {
        if (dirty || table != t || now >= nextChange) {
            compile(t, now);
        }
        return values[idx];
    }

    /** The combined, clamped value of stat {@code idx} at tick {@code tick}, from the sources (any tick). No allocation. */
    public double at(BodyStats.Table t, int idx, long tick) {
        BodyStat st = t.stat(idx);
        boolean product = st.combine() == BodyStat.Combine.PRODUCT;
        double v = st.neutral();
        for (int s = 0; s < sources.size(); s++) {
            Source src = sources.get(s);
            resolve(src, t);
            if (!src.covers(tick)) {
                continue;
            }
            for (int r = 0; r < src.idx.length; r++) {
                if (src.idx[r] == idx) {
                    v = product ? v * src.amount[r] : v + src.amount[r];
                }
            }
        }
        return st.clamp(v);
    }

    /** The value with only the permanent sources (no timed one). */
    private double permanentAt(BodyStats.Table t, int idx) {
        return at(t, idx, Long.MIN_VALUE);
    }

    /** Whether a timed source on stat {@code idx} overlaps {@code (from, to)}. */
    private boolean timedTouches(BodyStats.Table t, int idx, long from, long to) {
        for (int s = 0; s < sources.size(); s++) {
            Source src = sources.get(s);
            resolve(src, t);
            if (src.timed() && src.until > from && src.from < to && src.on(idx)) {
                return true;
            }
        }
        return false;
    }

    /** The timed boundaries on {@code idx} strictly inside {@code (from, to)}, sorted, with both ends. */
    private long[] cuts(BodyStats.Table t, int idx, long from, long to) {
        long[] c = new long[2 + 2 * sources.size()];
        int n = 0;
        c[n++] = from;
        c[n++] = to;
        for (Source src : sources) {
            resolve(src, t);
            if (!src.timed() || !src.on(idx)) {
                continue;
            }
            if (src.from > from && src.from < to) {
                c[n++] = src.from;
            }
            if (src.until > from && src.until < to) {
                c[n++] = src.until;
            }
        }
        long[] s = Arrays.copyOf(c, n);
        Arrays.sort(s);
        return s;
    }

    /**
     * The clock time stat {@code idx} gives between ticks {@code from} and {@code to}: the integral of its value (a rate
     * multiplier). {@code (to - from) x value} with no timed source in the window; 0 when {@code to <= from}.
     */
    public double scaledTicks(BodyStats.Table t, int idx, long from, long to) {
        if (to <= from) {
            return 0.0;
        }
        if (!timedTouches(t, idx, from, to)) {
            return (to - from) * permanentAt(t, idx);
        }
        long[] c = cuts(t, idx, from, to);
        double sum = 0.0;
        for (int i = 0; i + 1 < c.length; i++) {
            if (c[i + 1] > c[i]) {
                sum += (c[i + 1] - c[i]) * at(t, idx, c[i]);
            }
        }
        return sum;
    }

    /** The first tick {@code t >= from} with {@code scaledTicks(idx, from, t) >= effective}; MAX_VALUE if the rate is 0. */
    public long reachAt(BodyStats.Table t, int idx, long from, double effective) {
        if (effective <= 0) {
            return from;
        }
        long end = from;
        for (Source src : sources) {
            resolve(src, t);
            if (src.timed() && src.on(idx)) {
                end = Math.max(end, src.until);
            }
        }
        double left = effective;
        if (end > from) {
            long[] c = cuts(t, idx, from, end);
            for (int i = 0; i + 1 < c.length; i++) {
                long len = c[i + 1] - c[i];
                if (len <= 0) {
                    continue;
                }
                double m = at(t, idx, c[i]);
                if (m > 0 && m * len >= left) {
                    return c[i] + (long) Math.ceil(left / m);
                }
                left -= m * len;
            }
        }
        double rate = permanentAt(t, idx);
        if (!(rate > 0)) {
            return Long.MAX_VALUE;
        }
        return end + (long) Math.ceil(left / rate);
    }

    // ---- writes ----

    /** Adds or replaces the source {@code id}. Marks the store for a compile. */
    public void put(ResourceLocation id, List<RowAtDegree> rows, Scope scope, long from, long until) {
        Source src = new Source(id, scope, rows, from, until);
        for (int i = 0; i < sources.size(); i++) {
            if (sources.get(i).id.equals(id)) {
                sources.set(i, src);
                dirty = true;
                return;
            }
        }
        sources.add(src);
        dirty = true;
    }

    /** Adds a timed source with a fresh id {@code castlelib:timed/<n>} (restoratives stack, as part 2d's did). */
    public ResourceLocation putTimed(List<RowAtDegree> rows, long from, long until) {
        int n = sources.size();
        ResourceLocation id;
        do {
            id = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, TIMED_PREFIX + from + "_" + n++);
        } while (has(id));
        put(id, rows, Scope.BODY, from, until);
        return id;
    }

    public boolean has(ResourceLocation id) {
        for (Source src : sources) {
            if (src.id.equals(id)) {
                return true;
            }
        }
        return false;
    }

    /** Removes the source {@code id}; true when it was there. */
    public boolean remove(ResourceLocation id) {
        boolean removed = sources.removeIf(s -> s.id.equals(id));
        dirty |= removed;
        return removed;
    }

    /** Drops the timed sources that ended at or before {@code tick} (they change nothing after it). No compile needed. */
    public void prune(long tick) {
        sources.removeIf(s -> s.timed() && s.until <= tick);
    }

    /** Moves every timed source by {@code delta} ticks (login rebase, a night asleep). */
    public void shiftTimed(long delta) {
        if (delta == 0) {
            return;
        }
        for (Source src : sources) {
            if (src.timed()) {
                src.from = src.from == Long.MIN_VALUE ? Long.MIN_VALUE : src.from + delta;
                src.until += delta;
                dirty = true;
            }
        }
    }

    /** Removes every timed source (tests). */
    public void clearTimed() {
        dirty |= sources.removeIf(Source::timed);
    }

    /** This store after a death: the soul sources of {@code old} only (body sources and timed ones are the body's). */
    public void copySoulFrom(ModifierStore old) {
        sources.clear();
        for (Source src : old.sources) {
            if (src.scope == Scope.SOUL) {
                sources.add(src.copy());
            }
        }
        dirty = true;
    }

    public void copyFrom(ModifierStore other) {
        sources.clear();
        for (Source src : other.sources) {
            sources.add(src.copy());
        }
        dirty = true;
    }

    /** The sources (read-only view). */
    public List<Source> sources() {
        return java.util.Collections.unmodifiableList(sources);
    }

    public boolean hasTimed() {
        for (Source src : sources) {
            if (src.timed()) {
                return true;
            }
        }
        return false;
    }

    public int compiles() {
        return compiles;
    }

    /** Compiles now (a change: set, remove). */
    public void compileNow(BodyStats.Table t, long now) {
        compile(t, now);
    }

    // ---- compile ----

    private void compile(BodyStats.Table t, long now) {
        int n = t.size();
        if (values.length != n) {
            values = new double[n];
        }
        for (int i = 0; i < n; i++) {
            values[i] = t.stat(i).neutral();
        }
        long next = NO_EXPIRY;
        for (Source src : sources) {
            resolve(src, t);
            if (src.timed()) {
                if (src.from > now) {
                    next = Math.min(next, src.from);
                } else if (src.until > now) {
                    next = Math.min(next, src.until);
                }
            }
            if (!src.covers(now)) {
                continue;
            }
            for (int r = 0; r < src.idx.length; r++) {
                int i = src.idx[r];
                values[i] = t.stat(i).combine() == BodyStat.Combine.PRODUCT ? values[i] * src.amount[r]
                        : values[i] + src.amount[r];
            }
        }
        for (int i = 0; i < n; i++) {
            values[i] = t.stat(i).clamp(values[i]);
        }
        table = t;
        nextChange = next;
        dirty = false;
        compiles++;
    }

    /** Resolves the rows of {@code src} against {@code t} once: unknown stats, wrong kinds and wrong-way rows are dropped. */
    private static void resolve(Source src, BodyStats.Table t) {
        if (src.resolvedFor == t) {
            return;
        }
        int[] idx = new int[src.rows.size()];
        double[] amount = new double[src.rows.size()];
        int k = 0;
        for (RowAtDegree rd : src.rows) {
            BodyRow row = rd.row();
            int i = t.index(row.stat());
            if (i < 0) {
                warn(src, row.stat(), "unknown body stat " + row.stat());
                continue;
            }
            BodyStat st = t.stat(i);
            boolean product = st.combine() == BodyStat.Combine.PRODUCT;
            if (product != (row instanceof ModifierRow)) {
                warn(src, row.stat(), (product ? "a point row on product stat " : "a multiplier row on sum stat ")
                        + row.stat());
                continue;
            }
            if (!(rd.degree() >= 0)) {
                warn(src, row.stat(), "negative degree " + rd.degree() + " on " + row.stat());
                continue;
            }
            double a = rd.amount();
            double delta = product ? a - 1.0 : a;
            boolean wrongWay = st.direction() == BodyStat.Direction.UP ? delta < 0 : delta > 0;
            if (wrongWay) {
                warn(src, row.stat(), "row moves " + st.side().getSerializedName() + " stat " + row.stat()
                        + " the wrong way (" + (product ? "x" + a : "+" + a) + "; USER T3, no offsets): ignored");
                continue;
            }
            idx[k] = i;
            amount[k] = a;
            k++;
        }
        src.idx = Arrays.copyOf(idx, k);
        src.amount = Arrays.copyOf(amount, k);
        src.resolvedFor = t;
    }

    private static void warn(Source src, ResourceLocation stat, String what) {
        String key = src.warnKey() + " " + stat;
        if (WARNED.add(key)) {
            String line = "castlelib body modifier source " + src.warnKey() + ": " + what;
            LOG.warn(line);
            if (WARNINGS.size() < 256) {
                WARNINGS.add(line);
            }
        }
    }
}
