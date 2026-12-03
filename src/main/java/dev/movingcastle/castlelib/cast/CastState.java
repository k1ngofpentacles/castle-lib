package dev.movingcastle.castlelib.cast;

import net.minecraft.world.InteractionHand;

/**
 * The read-only cast state of one entity, immutable; a new one is made only on a phase change (never per frame).
 * Progress of the phase at a render time {@code t = entity.tickCount + partialTick} is {@code (t - startTick) / length}
 * (clamped to 0..1) for WINDUP and RELEASE; HOLD has {@code length == -1} (open ended).
 *
 * @param kind      cast kind id, e.g. {@code castlelib:point}
 * @param phase     WINDUP, HOLD or RELEASE (never IDLE: no state means not casting)
 * @param startTick {@code entity.tickCount} when this phase started
 * @param length    ticks the phase lasts, or -1 for HOLD
 * @param hand      the hand using the wand (the release phase keeps the hand of the cast)
 * @param matched   what the kind was chosen by: the casts-file id (a spell part id or the focus item id) that matched,
 *                  or the focus item id when the default kind applied
 */
public record CastState(String kind, CastPhase.Phase phase, int startTick, int length, InteractionHand hand, String matched) {
}
