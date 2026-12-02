package dev.movingcastle.castlelib.physiology.modifier;

import java.util.List;

import dev.movingcastle.castlelib.physiology.Body;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * The body-modifier API (build note "Step 3"; horizons-schools §3.1, §4.2, §4.2a, §5). Another mod (Horizons: a Tuning, a
 * Signing, a supply, a threshold) declares <em>sources</em>: a list of rows at degrees on {@code castlelib:body_stat}
 * stats, scoped to the body (cleared at death) or the soul (copied through death). Each change recompiles one flat
 * per-player array; {@link #value} is an array read at action time. Sources on one stat combine (product or sum), then the
 * stat's one ceiling (and floor) clamps the total. A row that moves a stat the wrong way for its side is rejected with
 * one WARN per source and stat, and ignored ({@code USER} T3, "no offsets"). Server thread only.
 */
public final class BodyModifiers {
    private BodyModifiers() {
    }

    /**
     * Sets (adds or replaces) the source {@code source} with {@code rows}, no expiry. The body is first brought to now under
     * the old values, so the change applies from this tick on.
     */
    public static void set(ServerPlayer player, ResourceLocation source, List<RowAtDegree> rows, Scope scope) {
        change(player, source, rows, scope, ModifierStore.NO_EXPIRY);
    }

    /**
     * A timed source: {@link #set} with scope {@link Scope#BODY} that ends {@code ticks} server ticks from now (expiry is
     * checked at the next read or write; nothing ticks). The restoratives' {@code timed} verb is one of these.
     */
    public static void setTimed(ServerPlayer player, ResourceLocation source, List<RowAtDegree> rows, long ticks) {
        long now = player.server.getTickCount();
        change(player, source, rows, Scope.BODY, now + Math.max(1L, ticks));
    }

    /** Removes the source {@code source}; true when the player had it. */
    public static boolean remove(ServerPlayer player, ResourceLocation source) {
        ModifierStore store = Body.modifiers(player);
        if (!store.has(source)) {
            return false;
        }
        Body.settle(player);
        store.remove(source);
        store.compileNow(BodyStats.table(player.server), player.server.getTickCount());
        Body.changed(player);
        return true;
    }

    /** Whether the player holds the source {@code source}. */
    public static boolean has(ServerPlayer player, ResourceLocation source) {
        return Body.modifiers(player).has(source);
    }

    /**
     * The value of {@code stat} for the player now: every source combined, clamped to the stat's floor and ceiling; the
     * stat's neutral with no source; 1.0 for an unknown stat. An array read (a recompile first only after a timed source
     * started or ended). No allocation.
     */
    public static double value(ServerPlayer player, ResourceLocation stat) {
        BodyStats.Table t = BodyStats.table(player.server);
        int idx = t.index(stat);
        if (idx < 0) {
            return 1.0;
        }
        return Body.modifiers(player).value(t, idx, player.server.getTickCount());
    }

    /** The warnings logged so far (rejected rows; one per source and stat). */
    public static List<String> warnings() {
        return List.copyOf(ModifierStore.WARNINGS);
    }

    private static void change(ServerPlayer player, ResourceLocation source, List<RowAtDegree> rows, Scope scope,
                               long until) {
        Body.settle(player);
        long now = player.server.getTickCount();
        ModifierStore store = Body.modifiers(player);
        store.put(source, rows, scope, now, until);
        store.compileNow(BodyStats.table(player.server), now);
        Body.changed(player);
    }
}
