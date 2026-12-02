package dev.movingcastle.castlelib.physiology.restore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * {@link TimedModifiers} stored on the body (part 2d): a short list of {@code (stat, multiplier, from, until)} entries in
 * server ticks, pruned when the body commits past their end. Mutable, server thread only. Reads with no entry on the stat
 * allocate nothing.
 */
public final class StoredTimed implements TimedModifiers {
    /** One modifier, saved. */
    public record Entry(TimedStat stat, double multiplier, long from, long until) {
        static final Codec<TimedStat> STAT_CODEC = Codec.STRING.comapFlatMap(k -> {
            TimedStat s = TimedStat.byKey(k);
            return s == null ? DataResult.error(() -> "unknown timed stat " + k) : DataResult.success(s);
        }, TimedStat::key);

        public static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                STAT_CODEC.fieldOf("stat").forGetter(Entry::stat),
                Codec.DOUBLE.fieldOf("multiplier").forGetter(Entry::multiplier),
                Codec.LONG.fieldOf("from").forGetter(Entry::from),
                Codec.LONG.fieldOf("until").forGetter(Entry::until)
        ).apply(i, Entry::new));

        boolean covers(long t) {
            return from <= t && t < until;
        }
    }

    private final List<Entry> entries = new ArrayList<>();

    /** The entries (for the codec and tests). */
    public List<Entry> entries() {
        return entries;
    }

    @Override
    public double multiplier(TimedStat stat, long at) {
        double m = 1.0;
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (e.stat == stat && e.covers(at)) {
                m *= e.multiplier;
            }
        }
        return m;
    }

    private boolean touches(TimedStat stat, long from, long to) {
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (e.stat == stat && e.until > from && e.from < to) {
                return true;
            }
        }
        return false;
    }

    /** The sorted, distinct boundaries of the stat's entries strictly inside {@code (from, to)}, with both ends. */
    private long[] cuts(TimedStat stat, long from, long to) {
        long[] c = new long[2 + 2 * entries.size()];
        int n = 0;
        c[n++] = from;
        c[n++] = to;
        for (Entry e : entries) {
            if (e.stat != stat) {
                continue;
            }
            if (e.from > from && e.from < to) {
                c[n++] = e.from;
            }
            if (e.until > from && e.until < to) {
                c[n++] = e.until;
            }
        }
        long[] s = Arrays.copyOf(c, n);
        Arrays.sort(s);
        return s;
    }

    @Override
    public double scaledTicks(TimedStat stat, long from, long to) {
        if (to <= from) {
            return 0.0;
        }
        if (!touches(stat, from, to)) {
            return to - from;
        }
        long[] c = cuts(stat, from, to);
        double sum = 0.0;
        for (int i = 0; i + 1 < c.length; i++) {
            if (c[i + 1] > c[i]) {
                sum += (c[i + 1] - c[i]) * multiplier(stat, c[i]);
            }
        }
        return sum;
    }

    @Override
    public long reachAt(TimedStat stat, long from, double effective) {
        if (effective <= 0) {
            return from;
        }
        long end = from;
        for (Entry e : entries) {
            if (e.stat == stat) {
                end = Math.max(end, e.until);
            }
        }
        double left = effective;
        if (end > from) {
            long[] c = cuts(stat, from, end);
            for (int i = 0; i + 1 < c.length; i++) {
                long len = c[i + 1] - c[i];
                if (len <= 0) {
                    continue;
                }
                double m = multiplier(stat, c[i]);
                if (m * len >= left) {
                    return c[i] + (long) Math.ceil(left / m);
                }
                left -= m * len;
            }
        }
        return end + (long) Math.ceil(left);
    }

    @Override
    public void add(TimedStat stat, double multiplier, long from, long until) {
        if (stat == null || !(multiplier > 0) || until <= from) {
            return;
        }
        entries.add(new Entry(stat, multiplier, from, until));
    }

    /** Drops the entries that ended at or before {@code tick} (they change nothing after it). */
    public void prune(long tick) {
        entries.removeIf(e -> e.until <= tick);
    }

    /** Moves every entry by {@code delta} ticks (login rebase, a night asleep). */
    public void shift(long delta) {
        if (delta == 0 || entries.isEmpty()) {
            return;
        }
        entries.replaceAll(e -> new Entry(e.stat, e.multiplier, e.from + delta, e.until + delta));
    }

    public void clear() {
        entries.clear();
    }

    public void copyFrom(StoredTimed other) {
        entries.clear();
        entries.addAll(other.entries);
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }
}
