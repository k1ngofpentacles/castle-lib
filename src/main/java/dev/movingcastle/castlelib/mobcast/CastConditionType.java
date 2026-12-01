package dev.movingcastle.castlelib.mobcast;

import com.mojang.serialization.MapCodec;

/** The registered kind of a condition: its own fields, beside {@code type}. */
public record CastConditionType<C extends CastCondition>(MapCodec<C> codec) {}
