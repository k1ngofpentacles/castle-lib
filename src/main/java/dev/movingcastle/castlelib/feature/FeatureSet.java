package dev.movingcastle.castlelib.feature;

import java.util.EnumSet;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A set of requested {@link Feature}s that can be frozen once. {@link CastleLibFeatures} holds the one global instance; the
 * class is public so tests can drive their own copy. Thread-safe: mod constructors run in parallel.
 */
public final class FeatureSet {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");

    private final Object lock = new Object();
    private final EnumSet<Feature> requested = EnumSet.noneOf(Feature.class);
    private volatile int mask;
    private volatile boolean frozen;

    /** Adds features; after {@link #freeze} it logs a warning naming the caller and changes nothing. */
    public void require(Feature... features) {
        synchronized (lock) {
            if (frozen) {
                LOGGER.warn("[castlelib] require({}) from {} came after the feature set froze ({}) and is ignored",
                        java.util.Arrays.toString(features), caller(), requested);
                return;
            }
            for (Feature f : features) {
                requested.add(f);
            }
            mask = bits(requested);
        }
    }

    /** Whether the feature is requested (final once frozen). */
    public boolean enabled(Feature feature) {
        return (mask & (1 << feature.ordinal())) != 0;
    }

    public boolean frozen() {
        return frozen;
    }

    /** A copy of the requested set. */
    public Set<Feature> requested() {
        synchronized (lock) {
            return EnumSet.copyOf(requested.isEmpty() ? EnumSet.noneOf(Feature.class) : requested);
        }
    }

    /** Freezes the set; true only for the call that froze it. Logs the final set once. */
    public boolean freeze() {
        synchronized (lock) {
            if (frozen) {
                return false;
            }
            frozen = true;
            LOGGER.info("[castlelib] features: {}", requested.isEmpty() ? "none" : requested.toString().toLowerCase(java.util.Locale.ROOT));
            return true;
        }
    }

    private static int bits(Set<Feature> set) {
        int m = 0;
        for (Feature f : set) {
            m |= 1 << f.ordinal();
        }
        return m;
    }

    private static String caller() {
        return StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).walk(frames -> frames
                .map(StackWalker.StackFrame::getDeclaringClass)
                .filter(c -> c != FeatureSet.class && c != CastleLibFeatures.class)
                .findFirst().map(Class::getName).orElse("unknown"));
    }
}
