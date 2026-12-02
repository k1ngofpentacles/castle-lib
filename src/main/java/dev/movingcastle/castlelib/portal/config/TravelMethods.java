package dev.movingcastle.castlelib.portal.config;

import dev.movingcastle.castlelib.portal.PortalBootstrap;
import dev.movingcastle.castlelib.portal.PortalIds;
import net.minecraft.resources.ResourceLocation;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public final class TravelMethods {
    public static final ResourceLocation NETHER = PortalIds.id("nether");

    private static final String PREFIX = PortalIds.PREFIX;
    private static final int NORMALIZED_CACHE_LIMIT = 256;

    private static final Map<String, String> NORMALIZED = new ConcurrentHashMap<>();
    private static final AtomicLong GENERATION = new AtomicLong();

    private static volatile List<? extends String> cachedSource;
    private static volatile Set<String> disabled = Set.of();

    private TravelMethods() {}

    public static long generation() {
        disabled();
        return GENERATION.get();
    }

    public static boolean isEnabled(ResourceLocation id) {
        Set<String> off = disabled();
        return off.isEmpty() || !off.contains(normalize(id));
    }

    public static boolean isEnabled(String id) {
        Set<String> off = disabled();
        return off.isEmpty() || !off.contains(normalize(id));
    }

    public static Set<String> disabledIds() {
        return disabled();
    }

    private static Set<String> disabled() {
        if (!AeroPortalsConfig.SPEC.isLoaded()) return Set.of();

        List<? extends String> current = AeroPortalsConfig.DISABLED_TRAVEL_METHODS.get();
        if (current == cachedSource) return disabled;

        Set<String> parsed = new LinkedHashSet<>();
        for (String entry : current) {
            if (entry == null) continue;
            String normalized = normalize(entry);
            if (!normalized.isEmpty()) parsed.add(normalized);
        }
        disabled = Set.copyOf(parsed);
        cachedSource = current;
        GENERATION.incrementAndGet();
        PortalBootstrap.LOGGER.info("[CastleLib/portals] disabled travel methods: {}", parsed.isEmpty() ? "none" : parsed);
        return disabled;
    }

    private static String normalize(ResourceLocation id) {
        return PortalIds.shortName(id);
    }

    private static String normalize(String id) {
        String cached = NORMALIZED.get(id);
        if (cached != null) return cached;

        String trimmed = id.trim().toLowerCase(Locale.ROOT);
        String normalized = trimmed.startsWith(PREFIX) ? trimmed.substring(PREFIX.length()) : trimmed;
        if (NORMALIZED.size() < NORMALIZED_CACHE_LIMIT) NORMALIZED.put(id, normalized);
        return normalized;
    }
}
