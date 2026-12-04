package dev.movingcastle.castlelib.api.anim;

import dev.movingcastle.castlelib.anim.AnimSignalNet;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;

/**
 * Unfrozen before Castle Lib animation 1.0: names may change.
 *
 * <p>The server side of the animation signal. A signal is a namespaced id registered in server data
 * ({@code data/<ns>/castlelib/anim_signals/<path>.json}: {@code tell}, {@code hold}, {@code cancels}, {@code max_ticks}).
 * {@link #send} tells the entity and everyone tracking it that something started, with a duration in ticks and a one-byte
 * argument; what is drawn is decided on each client by its bindings ({@code assets/<ns>/rig/bindings}), so a pack maker
 * can rebind any signal without code. Several signals for one entity in one tick travel in one payload, flushed at the end
 * of the server tick. An unknown id logs one WARN and sends nothing. Server main thread only.
 *
 * <p>A signal registered {@code hold} (or sent with {@link #hold}) is also kept on the entity, expires lazily with no tick
 * handler, and is re-sent to a player who starts tracking the entity and to the player itself at login. Durations are
 * clamped to 1 .. the signal's {@code max_ticks}; an argument is its low 8 bits.
 */
public final class AnimSignals {
    private AnimSignals() {
    }

    /** Sends the signal to the entity and its trackers, at the end of this tick. False when refused. */
    public static boolean send(Entity entity, ResourceLocation signalId, int durationTicks, int arg) {
        return AnimSignalNet.send(entity, signalId, durationTicks, arg, false);
    }

    /**
     * Sends the signal at once to the entity's trackers only, not to the entity itself (the attacker's own client starts its
     * own clip: the {@code strike} signal). Not merged into the tick's payload. False when refused.
     */
    public static boolean sendToTrackers(Entity entity, ResourceLocation signalId, int durationTicks, int arg) {
        return AnimSignalNet.sendToTrackers(entity, signalId, durationTicks, arg);
    }

    /** Like {@link #send}, and keeps the signal on the entity whether or not it is registered as a hold. */
    public static boolean hold(Entity entity, ResourceLocation signalId, int durationTicks, int arg) {
        return AnimSignalNet.send(entity, signalId, durationTicks, arg, true);
    }

    /** Ends a held signal early: forgets it and tells watchers (duration 0). False when the entity held nothing of it. */
    public static boolean release(Entity entity, ResourceLocation signalId) {
        return AnimSignalNet.release(entity, signalId);
    }
}
