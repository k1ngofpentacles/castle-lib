package dev.movingcastle.castlelib.canary;

import cpw.mods.jarhandling.SecureJar;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModFileInfo;
import net.neoforged.neoforgespi.language.IModInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Startup check (once, on a daemon thread, never per tick) that every mod built for Thaumaturge finds the Thaumaturge
 * classes and members it refers to. Works on class file bytes only: no class is loaded, so it cannot throw
 * {@code NoClassDefFoundError} itself. It only logs; it never throws.
 */
public final class HostCanary {
    public static final String HOST_ID = "thaumaturge";
    public static final String PREFIX = "com/leclowndu93150/thaumaturge/";
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static final int SHOWN = 8;

    private static volatile Result last;

    /** Outcome of one run: misses per mod id (only mods with misses), and the counts. */
    public record Result(Map<String, List<String>> misses, int modsChecked, int references, long millis) {
    }

    private HostCanary() {
    }

    /** The result of the finished run, or null while it runs (or if it never ran). */
    public static Result lastResult() {
        return last;
    }

    /** Starts the check on a daemon thread; returns at once. */
    public static void start() {
        Thread t = new Thread(HostCanary::runSafely, "castlelib-host-canary");
        t.setDaemon(true);
        t.start();
    }

    /** Whether Thaumaturge's class {@code internalName} declares (or inherits inside Thaumaturge) the member. */
    public static boolean declares(String internalName, String name, String desc) {
        try {
            Path root = hostRoot();
            if (root == null) return false;
            return new Host(root).hasMember(internalName, name, desc, new HashSet<>());
        } catch (Throwable t) {
            LOGGER.debug("[castlelib] Host canary declares() failed", t);
            return false;
        }
    }

    private static Path hostRoot() {
        IModFileInfo info = ModList.get().getModFileById(HOST_ID);
        if (info == null) return null;
        SecureJar jar = info.getFile().getSecureJar();
        return jar.getRootPath();
    }

    private static void runSafely() {
        try {
            run();
        } catch (Throwable t) {
            LOGGER.debug("[castlelib] Host canary stopped", t);
        }
    }

    private static void run() {
        long start = System.nanoTime();
        Path hostRoot = hostRoot();
        if (hostRoot == null) {
            last = new Result(Map.of(), 0, 0, 0);
            return;
        }
        Host host = new Host(hostRoot);
        String hostVersion = ModList.get().getModContainerById(HOST_ID)
                .map(c -> c.getModInfo().getVersion().toString()).orElse("?");
        Map<String, List<String>> misses = new LinkedHashMap<>();
        int mods = 0;
        int refs = 0;
        for (IModInfo mod : ModList.get().getMods()) {
            try {
                if (HOST_ID.equals(mod.getModId()) || !dependsOnHost(mod)) continue;
                mods++;
                Set<String> classes = new LinkedHashSet<>();
                Set<ClassFileScanner.MemberRef> members = new LinkedHashSet<>();
                collect(mod.getOwningFile().getFile().getSecureJar().getRootPath(), classes, members);
                refs += classes.size() + members.size();
                List<String> missing = new ArrayList<>();
                Set<String> missingClasses = new HashSet<>();
                for (String c : classes) {
                    if (!host.hasClass(c)) {
                        missing.add(c.substring(PREFIX.length()));
                        missingClasses.add(c);
                    }
                }
                for (ClassFileScanner.MemberRef m : members) {
                    // a member of a missing class is already reported by its class
                    if (missingClasses.contains(m.owner())) continue;
                    if (!host.hasMember(m.owner(), m.name(), m.desc(), new HashSet<>())) {
                        missing.add(m.owner().substring(PREFIX.length()) + "." + m.name() + m.desc());
                    }
                }
                if (!missing.isEmpty()) {
                    misses.put(mod.getModId(), Collections.unmodifiableList(missing));
                    String shown = String.join(", ", missing.subList(0, Math.min(SHOWN, missing.size())));
                    String more = missing.size() > SHOWN ? ", and " + (missing.size() - SHOWN) + " more" : "";
                    LOGGER.warn("[castlelib] Host canary: {} {} uses {} Thaumaturge class(es)/member(s) that Thaumaturge {} "
                                    + "does not have, so parts of it may crash: {}{}",
                            mod.getModId(), mod.getVersion(), missing.size(), hostVersion, shown, more);
                }
            } catch (Throwable t) {
                LOGGER.debug("[castlelib] Host canary skipped {}", mod.getModId(), t);
            }
        }
        long ms = (System.nanoTime() - start) / 1_000_000L;
        LOGGER.info("[castlelib] Host canary: checked {} mod(s), {} Thaumaturge references, {} ms", mods, refs, ms);
        last = new Result(Collections.unmodifiableMap(misses), mods, refs, ms);
    }

    private static boolean dependsOnHost(IModInfo mod) {
        for (IModInfo.ModVersion d : mod.getDependencies()) {
            if (HOST_ID.equals(d.getModId())) return true;
        }
        return false;
    }

    private static void collect(Path root, Set<String> classes, Set<ClassFileScanner.MemberRef> members) throws Exception {
        List<Path> files;
        try (Stream<Path> s = Files.walk(root)) {
            files = s.filter(p -> p.toString().endsWith(".class") && !p.getFileName().toString().equals("module-info.class")).toList();
        }
        for (Path f : files) {
            try {
                ClassFileScanner.Refs r = ClassFileScanner.scanRefs(Files.readAllBytes(f), PREFIX);
                classes.addAll(r.classes());
                members.addAll(r.members());
            } catch (Throwable t) {
                LOGGER.debug("[castlelib] Host canary could not read {}", f, t);
            }
        }
    }

    /** Thaumaturge's class files, parsed once each. */
    private static final class Host {
        private final Path root;
        private final Map<String, ClassFileScanner.Declared> cache = new HashMap<>();
        private final Set<String> absent = new HashSet<>();
        private final Set<String> unreadable = new HashSet<>();

        Host(Path root) {
            this.root = root;
        }

        /** True if the class file exists; one that exists but does not parse counts as present (unknown, never a false WARN). */
        boolean hasClass(String internalName) {
            return declared(internalName) != null || unreadable.contains(internalName);
        }

        private ClassFileScanner.Declared declared(String internalName) {
            ClassFileScanner.Declared d = cache.get(internalName);
            if (d != null || absent.contains(internalName)) return d;
            try {
                if (internalName.startsWith(PREFIX)) {
                    Path p = root.resolve(internalName + ".class");
                    if (Files.isRegularFile(p)) {
                        d = ClassFileScanner.scanDeclared(Files.readAllBytes(p));
                    }
                } else {
                    // a super class or interface outside Thaumaturge (vanilla, NeoForge, java): read its bytes as a
                    // resource, never load it
                    byte[] bytes = outsideBytes(internalName + ".class");
                    if (bytes != null) d = ClassFileScanner.scanDeclared(bytes);
                }
            } catch (Throwable t) {
                LOGGER.debug("[castlelib] Host canary could not read {}", internalName, t);
                unreadable.add(internalName);
                d = null;
            }
            if (d == null) absent.add(internalName);
            else cache.put(internalName, d);
            return d;
        }

        private static byte[] outsideBytes(String resource) throws java.io.IOException {
            ClassLoader[] loaders = {Thread.currentThread().getContextClassLoader(), HostCanary.class.getClassLoader(),
                    ClassLoader.getSystemClassLoader()};
            for (ClassLoader cl : loaders) {
                if (cl == null) continue;
                try (java.io.InputStream in = cl.getResourceAsStream(resource)) {
                    if (in != null) return in.readAllBytes();
                }
            }
            return null;
        }

        /**
         * Whether {@code owner} or one of its super classes / interfaces declares the member. Classes outside Thaumaturge
         * are read as bytes too (so a made-up member is not excused by {@code java/lang/Object}); an outside class whose
         * bytes cannot be read counts as declaring it (unknown, not ours to flag).
         */
        boolean hasMember(String owner, String name, String desc, Set<String> seen) {
            if (owner == null) return false;
            if (!seen.add(owner)) return false;
            ClassFileScanner.Declared d = declared(owner);
            if (d == null) return !owner.startsWith(PREFIX) || unreadable.contains(owner);
            if (d.members().contains(name + desc)) return true;
            if (d.superName() != null && hasMember(d.superName(), name, desc, seen)) return true;
            for (String i : d.interfaces()) {
                if (hasMember(i, name, desc, seen)) return true;
            }
            return false;
        }
    }
}
