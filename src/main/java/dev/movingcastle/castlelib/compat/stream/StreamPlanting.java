package dev.movingcastle.castlelib.compat.stream;

import dev.movingcastle.castlelib.compat.stream.dt.DtPlanting;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The replant rules of the stream, free of Dynamic Trees types (species travel as ids; {@code dt/DtPlanting} holds the
 * Species-typed calls). Order of refusals: soil, spacing, vis; nothing is charged here ({@link StreamVis#payAll} does that).
 */
public final class StreamPlanting {
    public enum Refusal { NONE, SOIL, SPACING, VIS }

    private StreamPlanting() {
    }

    /** The species of the DT tree rooted at {@code rootPos}. */
    public static Optional<ResourceLocation> speciesAt(Level level, BlockPos rootPos) {
        return StreamGate.dtLoaded() ? DtPlanting.speciesIdAt(level, rootPos) : Optional.empty();
    }

    public static Refusal check(ServerLevel level, BlockPos site, ResourceLocation speciesId) {
        return check(level, site, speciesId, null, StreamTiers.replantVis(StreamTiers.tierOf(speciesId)));
    }

    /** {@code vis} 0 skips the vis test (a same-species replant is free). */
    public static Refusal check(ServerLevel level, BlockPos site, ResourceLocation speciesId, Player player, float vis) {
        if (!StreamGate.dtLoaded()) {
            return Refusal.SOIL;
        }
        var species = DtPlanting.species(speciesId);
        if (species.isEmpty() || !DtPlanting.soilOk(level, site, species.get())) {
            return Refusal.SOIL;
        }
        if (DtPlanting.SILVERWOOD.equals(speciesId) && DtPlanting.silverwoodNear(level, site)) {
            return Refusal.SPACING;
        }
        if (vis > 0.0F && !StreamVis.canPay(level, site, vis, player)) {
            return Refusal.VIS;
        }
        return Refusal.NONE;
    }

    /** Places the species' sapling at {@code site}; false when DT refuses. */
    public static boolean plant(Level level, BlockPos site, ResourceLocation speciesId) {
        if (!StreamGate.dtLoaded()) {
            return false;
        }
        return DtPlanting.species(speciesId).map(s -> DtPlanting.plant(level, site, s)).orElse(false);
    }

    /** A plain vanilla-style sapling block at {@code pos}: free, replaceable and survivable. */
    public static boolean plantVanilla(Level level, BlockPos pos, Block sapling) {
        BlockState target = sapling.defaultBlockState();
        if (!level.getBlockState(pos).canBeReplaced() || !target.canSurvive(level, pos)) {
            return false;
        }
        return level.setBlock(pos, target, 3);
    }
}
