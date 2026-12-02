package dev.movingcastle.castlelib.compat.homeostatic;

import homeostatic.common.castle.ClimateContributors;

/**
 * Registers {@link SableClimateContributor} with the fork's contributor registry. Names {@code homeostatic.*}, so it is called
 * only by {@link HomeostaticSableSetup}, and only when Homeostatic's castle API and Sable are both loaded.
 */
final class SableClimateRegistration {
    private SableClimateRegistration() {
    }

    static void register() {
        ClimateContributors.register(new SableClimateContributor());
    }
}
