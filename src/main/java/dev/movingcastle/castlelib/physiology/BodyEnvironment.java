package dev.movingcastle.castlelib.physiology;

import net.minecraft.server.level.ServerPlayer;

/**
 * What the body reads from the world (design §3.2 rule 8). The Homeostatic lane implements this in its own files and sets it
 * with {@link Physiology#setEnvironment}; the default {@link #NEUTRAL} makes every factor 1.
 */
public interface BodyEnvironment {
    /** Core temperature in steps: below 0 cold under LOW, above 0 hot over HIGH, 0 normal. */
    int coreSteps(ServerPlayer player);

    /** Water 0..1; 1 if unknown. */
    double water(ServerPlayer player);

    /** Adds water exhaustion (the crash's thirst share). */
    void addWaterExhaustion(ServerPlayer player, float amount);

    BodyEnvironment NEUTRAL = new BodyEnvironment() {
        @Override
        public int coreSteps(ServerPlayer player) {
            return 0;
        }

        @Override
        public double water(ServerPlayer player) {
            return 1.0;
        }

        @Override
        public void addWaterExhaustion(ServerPlayer player, float amount) {
        }
    };
}
