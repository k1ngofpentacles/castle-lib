package dev.movingcastle.castlelib.compat.homeostatic;

import homeostatic.common.castle.Climate;
import homeostatic.common.castle.ClimateSample;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** The only class that touches {@code homeostatic.*}; {@link HomeostaticClimate} loads it only when Homeostatic is present. */
final class HomeostaticLink {
    private HomeostaticLink() {
    }

    /** True when the fork's castle API is present (an upstream Homeostatic has no such class). */
    static boolean available() {
        try {
            return Climate.class != null && ClimateSample.class != null;
        } catch (LinkageError e) {
            return false;
        }
    }

    static ClimateReading sample(ServerLevel level, BlockPos pos) {
        ClimateSample s = Climate.climate(level, pos);
        return new ClimateReading(s.underground(), s.sheltered(), s.rawRadiation(), s.waterVolume(), true);
    }
}
