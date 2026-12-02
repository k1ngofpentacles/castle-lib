package dev.movingcastle.castlelib.compat.homeostatic;

import homeostatic.common.castle.Climate;
import homeostatic.common.castle.ClimateSample;
import homeostatic.common.temperature.TemperatureThreshold;
import homeostatic.common.water.WaterInfo;
import homeostatic.network.ITemperature;
import homeostatic.network.IWater;
import homeostatic.platform.Services;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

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

    /** Homeostatic's own temperature units in one degree Celsius (1 C = 1.8 F; F = mc x 44.86486486 + 25.27027027, TempHelper.convertMcTemp). */
    static final double MC_UNITS_PER_C = 1.8 / 44.86486486;

    /**
     * Core temperature in whole degrees C beyond the LOW / HIGH thresholds, rounded up: just over HIGH is +1, just under LOW is -1,
     * 0 between them inclusive and when the data is missing.
     */
    static int coreSteps(ServerPlayer player) {
        java.util.Optional<? extends ITemperature> data = Services.PLATFORM.getTemperatureData(player);
        if (data.isEmpty()) {
            return 0;
        }
        double core = data.get().getCoreTemperature();
        double high = TemperatureThreshold.HIGH.temperature;
        double low = TemperatureThreshold.LOW.temperature;
        if (core > high) {
            return (int) Math.ceil((core - high) / MC_UNITS_PER_C - 1.0e-9);
        }
        if (core < low) {
            return -(int) Math.ceil((low - core) / MC_UNITS_PER_C - 1.0e-9);
        }
        return 0;
    }

    /** Water level / max, clamped to 0..1; 1 when the data is missing. */
    static double water(ServerPlayer player) {
        java.util.Optional<? extends IWater> data = Services.PLATFORM.getWaterCapabilty(player);
        if (data.isEmpty()) {
            return 1.0;
        }
        double w = (double) data.get().getWaterLevel() / WaterInfo.MAX_WATER_LEVEL;
        return Math.max(0.0, Math.min(1.0, w));
    }

    /** As ActivityThirst.add: survival only, nothing for amount <= 0 or missing data. */
    static void addWaterExhaustion(ServerPlayer player, float amount) {
        if (amount <= 0.0F || player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL) {
            return;
        }
        Services.PLATFORM.getWaterCapabilty(player).ifPresent(data -> data.setWaterData(new WaterInfo(
                data.getWaterLevel(),
                data.getWaterSaturationLevel(),
                data.getWaterExhaustionLevel() + amount)));
    }

    static ClimateReading sample(ServerLevel level, BlockPos pos) {
        ClimateSample s = Climate.climate(level, pos);
        return new ClimateReading(s.underground(), s.sheltered(), s.rawRadiation(), s.waterVolume(), true);
    }
}
