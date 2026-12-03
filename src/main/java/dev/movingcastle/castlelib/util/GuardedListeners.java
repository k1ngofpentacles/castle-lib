package dev.movingcastle.castlelib.util;

import com.mojang.logging.LogUtils;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;
import org.slf4j.Logger;

/**
 * A list of callbacks that other mods add to a Castle Lib hook. A listener that throws is logged (hook name, listener class, owning mod)
 * and counted; its {@link #MAX_FAILURES}th failure removes it, so one broken mod cannot spam the log or break the hook. The other
 * listeners always run. An empty list costs one array-length check ({@link #isEmpty()}), and iterating allocates no lambda: pass the
 * call and its argument to {@link #forEach(BiConsumer, Object)}.
 */
public final class GuardedListeners<T> {
    /** The number of failures after which a listener is dropped (user's number). */
    public static final int MAX_FAILURES = 3;

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final AtomicLong DROPPED_TOTAL = new AtomicLong();
    private static final List<String> DROPPED_NAMES = new CopyOnWriteArrayList<>();

    private final String hook;
    private final CopyOnWriteArrayList<T> listeners = new CopyOnWriteArrayList<>();
    private final Map<T, AtomicInteger> failures = Collections.synchronizedMap(new IdentityHashMap<>());

    public GuardedListeners(String hookName) {
        this.hook = hookName;
    }

    public void add(T listener) {
        listeners.add(listener);
    }

    public void remove(T listener) {
        listeners.remove(listener);
        failures.remove(listener);
    }

    public boolean isEmpty() {
        return listeners.isEmpty();
    }

    /** Runs {@code call.accept(listener, arg)} for each listener, each in its own try/catch. */
    public <A> void forEach(BiConsumer<T, A> call, A arg) {
        for (T listener : listeners) {
            try {
                call.accept(listener, arg);
            } catch (Throwable t) {
                onFailure(listener, t);
            }
        }
    }

    /** How many times this listener has failed so far (0 for an unknown or dropped one). */
    public int failures(T listener) {
        AtomicInteger n = failures.get(listener);
        return n == null ? 0 : n.get();
    }

    private void onFailure(T listener, Throwable t) {
        int n = failures.computeIfAbsent(listener, k -> new AtomicInteger()).incrementAndGet();
        String cls = listener.getClass().getName();
        LOGGER.error("Listener failure {}/{} on hook '{}': {} (mod: {})", n, MAX_FAILURES, hook, cls, ownerOf(listener.getClass()), t);
        if (n >= MAX_FAILURES && listeners.remove(listener)) {
            failures.remove(listener);
            DROPPED_TOTAL.incrementAndGet();
            DROPPED_NAMES.add(hook + ": " + cls);
            LOGGER.error("Listener {} dropped from hook '{}' after {} failures", cls, hook, MAX_FAILURES);
        }
    }

    /** The mod whose file contains the class's package, or "unknown". Called on failure only. */
    private static String ownerOf(Class<?> cls) {
        try {
            ModList mods = ModList.get();
            if (mods == null) {
                return "unknown";
            }
            String pkgPath = cls.getPackageName().replace('.', '/');
            for (IModInfo mod : mods.getMods()) {
                Path root = mod.getOwningFile().getFile().getSecureJar().getRootPath();
                if (Files.exists(root.resolve(pkgPath))) {
                    return mod.getModId();
                }
            }
        } catch (Throwable ignored) {
            // the owner is only a log detail
        }
        return "unknown";
    }

    /** Listeners dropped so far, across all hooks (for pack-test reports). */
    public static long droppedTotal() {
        return DROPPED_TOTAL.get();
    }

    /** One "hook: listener class" entry per drop (for pack-test reports). */
    public static List<String> droppedNames() {
        return new ArrayList<>(DROPPED_NAMES);
    }
}
