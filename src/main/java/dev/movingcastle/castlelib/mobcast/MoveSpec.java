package dev.movingcastle.castlelib.mobcast;

/** A move's own fields. Dispatch codec: {@link CastRegistries#MOVE_SPEC_CODEC}. */
public interface MoveSpec {
    CastMoveType<?> type();
}
