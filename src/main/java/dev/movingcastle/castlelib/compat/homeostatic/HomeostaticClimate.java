package dev.movingcastle.castlelib.compat.homeostatic;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.ModList;

/**
 * Castle Lib's optional bridge to Homeostatic (the moving castle fork, branch castle). On demand only; nothing here runs
 * per tick.
 *
 * <p>With Homeostatic loaded, {@link #sample} calls the fork's {@code Climate.climate}. Without it, a coarse vanilla fallback
 * answers (see {@link ClimateReading}). {@link HomeostaticLink} is the only class that names {@code homeostatic.*}, so
 * this class loads without Homeostatic.
 */
public final class HomeostaticClimate {
    /** Homeostatic is loaded and the fork's castle API is on the class path. Checked once. */
    private static final boolean LOADED = ModList.get() != null && ModList.get().isLoaded("homeostatic") && HomeostaticLink.available();

    private HomeostaticClimate() {
    }

    /** True when {@link #sample} answers from Homeostatic. */
    public static boolean isHomeostaticPresent() {
        return LOADED;
    }

    /** Samples the climate for a body standing at {@code pos} (server thread). */
    public static ClimateReading sample(ServerLevel level, BlockPos pos) {
        if (LOADED) {
            return HomeostaticLink.sample(level, pos);
        }
        boolean sheltered = !level.canSeeSky(pos.above());
        boolean underground = sheltered && pos.getY() < level.getSeaLevel();
        return new ClimateReading(underground, sheltered, 0.0, 0.0, false);
    }
}
