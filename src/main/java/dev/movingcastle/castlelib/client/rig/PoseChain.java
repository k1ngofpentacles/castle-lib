package dev.movingcastle.castlelib.client.rig;

import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Rig P4b: a copy-on-write list of callbacks sorted by priority (lower runs first, ties in registration order), each run in
 * its own try/catch. Same failure rule as {@code util.GuardedListeners} (WARN on the first failure, dropped on the
 * {@value #MAX_FAILURES}th), but kept here because GuardedListeners only keeps insertion order and the priority order is
 * needed. Pure (no Minecraft classes) so the headless tests reach it. Running allocates nothing.
 */
final class PoseChain<M> {
    static final int MAX_FAILURES = 3;
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");

    private static final class Entry {
        final int priority;
        final long seq;
        final Object m;
        final AtomicInteger failures = new AtomicInteger();

        Entry(int priority, long seq, Object m) {
            this.priority = priority;
            this.seq = seq;
            this.m = m;
        }
    }

    private static final Entry[] NONE = new Entry[0];
    private static final Comparator<Entry> ORDER = Comparator.<Entry>comparingInt(e -> e.priority).thenComparingLong(e -> e.seq);

    private final String hook;
    private volatile Entry[] entries = NONE;
    private long seq;

    PoseChain(String hook) {
        this.hook = hook;
    }

    /** Adds the callback; true when this made the chain non-empty. */
    synchronized boolean add(int priority, M m) {
        for (Entry e : entries) {
            if (e.m == m) { // the same callback twice would run twice and survive one remove
                LOGGER.warn("[castlelib] rig {}: {} is already registered; ignored", hook, m.getClass().getName());
                return false;
            }
        }
        boolean wasEmpty = entries.length == 0;
        Entry[] n = Arrays.copyOf(entries, entries.length + 1);
        n[n.length - 1] = new Entry(priority, seq++, m);
        Arrays.sort(n, ORDER);
        entries = n;
        return wasEmpty;
    }

    /** Removes the callback; true when this made the chain empty. */
    synchronized boolean remove(M m) {
        Entry[] cur = entries;
        for (int i = 0; i < cur.length; i++) {
            if (cur[i].m == m) {
                if (cur.length == 1) {
                    entries = NONE;
                    return true;
                }
                Entry[] n = new Entry[cur.length - 1];
                System.arraycopy(cur, 0, n, 0, i);
                System.arraycopy(cur, i + 1, n, i, cur.length - i - 1);
                entries = n;
                return false;
            }
        }
        return false;
    }

    boolean isEmpty() {
        return entries.length == 0;
    }

    int size() {
        return entries.length;
    }

    /** The callback at this position of the run order (for tests). */
    @SuppressWarnings("unchecked")
    M at(int i) {
        return (M) entries[i].m;
    }

    @SuppressWarnings("unchecked")
    <A> void run(BiConsumer<M, A> call, A arg) {
        for (Entry e : entries) {
            try {
                call.accept((M) e.m, arg);
            } catch (Throwable t) {
                int n = e.failures.incrementAndGet();
                if (n == 1 || n >= MAX_FAILURES) {
                    LOGGER.warn("[castlelib] rig {}: {} failed ({}/{}){}", hook, e.m.getClass().getName(), n, MAX_FAILURES, n >= MAX_FAILURES ? "; dropped" : "", t);
                }
                if (n >= MAX_FAILURES) {
                    remove((M) e.m);
                }
            }
        }
    }
}
