package dev.movingcastle.castlelib.structure;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * {@code castlelib:palette}: re-skins placeholder blocks of a placed template into a palette (or a mix) of the faction.
 * The seed of a placement is derived from the template origin, so one placement is deterministic and different
 * placements of the same template differ.
 */
public final class PaletteProcessor extends StructureProcessor {
    public static final int DEFAULT_CELL = 4;
    public static final MapCodec<PaletteProcessor> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            WeightedPalette.CODEC.listOf().fieldOf("palettes").forGetter(p -> p.palettes),
            Codec.intRange(1, 64).optionalFieldOf("cell", DEFAULT_CELL).forGetter(p -> p.cell))
            .apply(i, PaletteProcessor::new));
    public static final StructureProcessorType<PaletteProcessor> TYPE = () -> CODEC;

    private final List<WeightedPalette> palettes;
    private final int cell;

    public PaletteProcessor(List<WeightedPalette> palettes, int cell) {
        this.palettes = List.copyOf(palettes);
        this.cell = cell;
    }

    @Nullable
    @Override
    public StructureTemplate.StructureBlockInfo processBlock(LevelReader level, BlockPos offset, BlockPos pos,
            StructureTemplate.StructureBlockInfo raw, StructureTemplate.StructureBlockInfo placed, StructurePlaceSettings settings) {
        BlockState state = placed.state();
        BlockState swapped = PaletteSwap.swap(state, palettes, cell, offset.asLong(), placed.pos());
        if (swapped == state) {
            return placed;
        }
        var nbt = swapped.getBlock().getClass() == state.getBlock().getClass() ? placed.nbt() : null;
        return new StructureTemplate.StructureBlockInfo(placed.pos(), swapped, nbt);
    }

    @Override
    protected StructureProcessorType<?> getType() {
        return TYPE;
    }
}
