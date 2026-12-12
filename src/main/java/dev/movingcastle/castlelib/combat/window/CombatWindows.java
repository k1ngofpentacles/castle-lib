package dev.movingcastle.castlelib.combat.window;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.combat.CombatHooks;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * Timed combat windows (design: docs/design/castle-lib-combat.md section 2): perfect block (PerfectBlock.KIND), bash, dodge. One entry per
 * entity per kind; a re-open replaces. Server side only (calls on a client level do nothing and report closed).
 * <p>
 * Nothing ticks: an entry holds its game-time expiry and is dropped lazily when it is next read after running out, and
 * on death, logout, dimension change, leaving the level and server stop. Every listener returns at once while no window
 * is open anywhere.
 */
// Split S1b: registered on the game bus by CastleLibFeatures only when COMBAT_WINDOWS is enabled.
public final class CombatWindows {
    public static final ResourceLocation BASH = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "bash");
    public static final ResourceLocation DODGE = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "dodge");

    /**
     * An open window: the game tick it opened, the first tick it reads open ({@code startsAt}, = {@code openedAt} unless it was opened with a start in the
     * future, {@link #openExactDelayed}) and the first tick it is closed again.
     */
    private record Window(long openedAt, long startsAt, long expiresAt) {
    }

    private static final Map<UUID, Map<ResourceLocation, Window>> OPEN = new HashMap<>();

    private CombatWindows() {
    }

    /** {@code baseTicks} x {@link CombatHooks#windowScale}, rounded, at least 1. */
    public static int scaledLength(LivingEntity entity, int baseTicks) {
        return Math.max(1, (int) Math.round(baseTicks * CombatHooks.windowScale(entity)));
    }

    /**
     * Opens (or re-opens, replacing) the window {@code kind} for {@code entity} for the scaled {@code baseTicks}. Returns
     * the expiry tick (the first game tick the window is closed), or -1 on a client level.
     */
    public static long open(LivingEntity entity, ResourceLocation kind, int baseTicks) {
        return open(entity, kind, 0, baseTicks);
    }

    /**
     * As {@link #open(LivingEntity, ResourceLocation, int)} for a window whose useful span starts {@code delayTicks} after
     * opening (the perfect block: vanilla blocks only from the fifth tick of use). Expiry = now + delay + the scaled
     * length, so the scaled span counts from the end of the delay and is at least 1 tick. The window reads open for the
     * whole span, delay included; {@link #openedAt} is the opening tick.
     */
    public static long open(LivingEntity entity, ResourceLocation kind, int delayTicks, int baseTicks) {
        if (entity.level().isClientSide) {
            return -1L;
        }
        long now = entity.level().getGameTime();
        long expiresAt = now + Math.max(0, delayTicks) + scaledLength(entity, baseTicks);
        OPEN.computeIfAbsent(entity.getUUID(), id -> new HashMap<>(4)).put(kind, new Window(now, now, expiresAt));
        return expiresAt;
    }

    /**
     * Opens (or re-opens) {@code kind} for exactly {@code ticks} (at least 1), NOT scaled by {@link CombatHooks#windowScale}:
     * for windows the caller has already scaled by another hook (the dodge's i-frames by {@code iframeScale}).
     */
    public static long openExact(LivingEntity entity, ResourceLocation kind, int ticks) {
        if (entity.level().isClientSide) {
            return -1L;
        }
        long now = entity.level().getGameTime();
        long expiresAt = now + Math.max(1, ticks);
        OPEN.computeIfAbsent(entity.getUUID(), id -> new HashMap<>(4)).put(kind, new Window(now, now, expiresAt));
        return expiresAt;
    }

    /**
     * PROVISIONAL(dodge-iframes-late): opens (or re-opens) {@code kind} so that it reads open from {@code delayTicks} after now for exactly {@code ticks}
     * (at least 1, not scaled by {@link CombatHooks#windowScale}): open on now+delay .. now+delay+ticks-1, closed before and after. The window is one entry
     * with a start tick, read lazily like the rest (no per-tick work, no scheduled opening); {@link #openedAt} stays the tick of this call. Returns the
     * expiry tick, or -1 on a client level.
     */
    public static long openExactDelayed(LivingEntity entity, ResourceLocation kind, int delayTicks, int ticks) {
        if (entity.level().isClientSide) {
            return -1L;
        }
        long now = entity.level().getGameTime();
        long startsAt = now + Math.max(0, delayTicks);
        long expiresAt = startsAt + Math.max(1, ticks);
        OPEN.computeIfAbsent(entity.getUUID(), id -> new HashMap<>(4)).put(kind, new Window(now, startsAt, expiresAt));
        return expiresAt;
    }

    /** Whether the window is open now (a start still in the future reads closed, an entry that ran out is dropped). */
    public static boolean isOpen(LivingEntity entity, ResourceLocation kind) {
        return live(entity, kind) != null;
    }

    /** The game tick the window was opened (a window with a start still in the future counts), or -1 if there is none. */
    public static long openedAt(LivingEntity entity, ResourceLocation kind) {
        Window w = entry(entity, kind);
        return w == null ? -1L : w.openedAt();
    }

    /** The first game tick the window is closed (a window with a start still in the future counts), or -1 if there is none. */
    public static long expiresAt(LivingEntity entity, ResourceLocation kind) {
        Window w = entry(entity, kind);
        return w == null ? -1L : w.expiresAt();
    }

    /** The first game tick the window reads open (its opening tick, or the later start of {@link #openExactDelayed}), or -1 if there is none. */
    public static long startsAt(LivingEntity entity, ResourceLocation kind) {
        Window w = entry(entity, kind);
        return w == null ? -1L : w.startsAt();
    }

    /** One-shot use: true and the window closes if it was open; false otherwise. */
    public static boolean consume(LivingEntity entity, ResourceLocation kind) {
        if (live(entity, kind) == null) {
            return false;
        }
        close(entity, kind);
        return true;
    }

    public static void close(LivingEntity entity, ResourceLocation kind) {
        if (OPEN.isEmpty()) {
            return;
        }
        Map<ResourceLocation, Window> windows = OPEN.get(entity.getUUID());
        if (windows != null && windows.remove(kind) != null && windows.isEmpty()) {
            OPEN.remove(entity.getUUID());
        }
    }

    public static void closeAll(LivingEntity entity) {
        if (!OPEN.isEmpty()) {
            OPEN.remove(entity.getUUID());
        }
    }

    /** Entities holding any entry (expired ones not yet read included); for tests and diagnostics. */
    public static int trackedEntities() {
        return OPEN.size();
    }

    /** Whether {@code entity} holds any entry, run out or not (tests: proves a cleanup removed it). */
    public static boolean tracked(LivingEntity entity) {
        return !OPEN.isEmpty() && OPEN.containsKey(entity.getUUID());
    }

    private static Window live(LivingEntity entity, ResourceLocation kind) {
        Window w = entry(entity, kind);
        return w == null || entity.level().getGameTime() < w.startsAt() ? null : w;
    }

    /** The entry of {@code kind}, started or not; one that ran out is dropped here. */
    private static Window entry(LivingEntity entity, ResourceLocation kind) {
        if (OPEN.isEmpty() || entity.level().isClientSide) {
            return null;
        }
        Map<ResourceLocation, Window> windows = OPEN.get(entity.getUUID());
        if (windows == null) {
            return null;
        }
        Window w = windows.get(kind);
        if (w == null) {
            return null;
        }
        if (entity.level().getGameTime() >= w.expiresAt()) {
            windows.remove(kind);
            if (windows.isEmpty()) {
                OPEN.remove(entity.getUUID());
            }
            return null;
        }
        return w;
    }

    // ------------------------------------------------------------------------------ cleanup

    @SubscribeEvent
    public static void died(LivingDeathEvent event) {
        if (!OPEN.isEmpty() && !event.getEntity().level().isClientSide) {
            OPEN.remove(event.getEntity().getUUID());
        }
    }

    @SubscribeEvent
    public static void loggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!OPEN.isEmpty()) {
            OPEN.remove(event.getEntity().getUUID());
        }
    }

    @SubscribeEvent
    public static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!OPEN.isEmpty()) {
            OPEN.remove(event.getEntity().getUUID());
        }
    }

    /** Mobs changing dimension, unloading or being discarded; players leaving a level (dimension change, respawn). */
    @SubscribeEvent
    public static void left(EntityLeaveLevelEvent event) {
        if (!OPEN.isEmpty() && !event.getLevel().isClientSide && event.getEntity() instanceof LivingEntity living) {
            OPEN.remove(living.getUUID());
        }
    }

    @SubscribeEvent
    public static void serverStopped(ServerStoppedEvent event) {
        OPEN.clear();
    }
}
