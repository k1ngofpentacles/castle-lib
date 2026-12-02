package dev.movingcastle.castlelib.physiology.modifier;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

import net.minecraft.resources.ResourceLocation;

/**
 * A row on one body stat: a {@link ModifierRow} {@code {stat, full}} for a product stat, or a {@link PointRow}
 * {@code {stat, per_unit}} for a sum stat. {@link #MAP_CODEC} picks by the field present, so another mod's JSON can embed a
 * row's fields inline (Horizons' {@code path_<branch>.json}).
 */
public sealed interface BodyRow permits ModifierRow, PointRow {
    /** The stat id ({@code castlelib:body_stat} entry). */
    ResourceLocation stat();

    /** The row's amount at degree {@code d}: a multiplier for a {@link ModifierRow}, a point sum for a {@link PointRow}. */
    double at(double d);

    MapCodec<BodyRow> MAP_CODEC = Codec.mapEither(ModifierRow.MAP_CODEC, PointRow.MAP_CODEC).xmap(
            e -> e.map(m -> (BodyRow) m, p -> (BodyRow) p),
            r -> r instanceof ModifierRow m ? Either.left(m) : Either.right((PointRow) r));

    Codec<BodyRow> CODEC = MAP_CODEC.codec();
}
