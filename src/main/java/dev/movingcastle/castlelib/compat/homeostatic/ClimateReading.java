package dev.movingcastle.castlelib.compat.homeostatic;

/**
 * What {@link HomeostaticClimate#sample} reports for a position.
 *
 * @param underground      true when the surroundings see no sky. With Homeostatic: its scan-box rule (always false outside the
 *                         overworld). Without it: sheltered and below sea level, which is coarse.
 * @param sheltered        true when no sky is seen from the position. With Homeostatic: the 5 x 5 columns around the eye. Without
 *                         it: only the one column above the position, which is coarse.
 * @param radiation        heat radiated by nearby blocks, before any armour or Fire Resistance reduction. Without Homeostatic
 *                         there is no radiation data, so this is 0.
 * @param waterVolume      share of water blocks around the position, 0 to 1. Without Homeostatic this is 0.
 * @param fromHomeostatic  true when the numbers come from the Homeostatic fork, false for the coarse vanilla fallback
 */
public record ClimateReading(boolean underground, boolean sheltered, double radiation, double waterVolume,
                             boolean fromHomeostatic) {
}
