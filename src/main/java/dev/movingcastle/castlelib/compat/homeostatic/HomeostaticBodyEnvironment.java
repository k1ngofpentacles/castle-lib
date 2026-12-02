package dev.movingcastle.castlelib.compat.homeostatic;

import dev.movingcastle.castlelib.physiology.BodyEnvironment;
import net.minecraft.server.level.ServerPlayer;

/** The body's view of Homeostatic: core temperature in degrees beyond the thresholds, water, water exhaustion. Names no Homeostatic class. */
public final class HomeostaticBodyEnvironment implements BodyEnvironment {
    @Override
    public int coreSteps(ServerPlayer player) {
        return HomeostaticLink.coreSteps(player);
    }

    @Override
    public double water(ServerPlayer player) {
        return HomeostaticLink.water(player);
    }

    @Override
    public void addWaterExhaustion(ServerPlayer player, float amount) {
        HomeostaticLink.addWaterExhaustion(player, amount);
    }
}
