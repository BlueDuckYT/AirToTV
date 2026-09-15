package com.fishsim.sim.config;

/**
 * A biome definition (SPEC.md §4.9): matched against a pixel color in the map image
 * ({@link EnvironmentConfig#mapImage}) to decide which world cells belong to it.
 */
public final class BiomeSpec {

    public String id = "";

    /** Hex color ("#RRGGBB") matched (nearest, for anti-aliased edges) against the map image. */
    public String mapColor = "#000000";

    /** Baseline temperature before the depth gradient (see {@link EnvironmentConfig}) is applied. */
    public double temperature = 15.0;

    /** Baseline light level (0 = dark) before depth attenuation. */
    public double light = 1.0;

    /** Multiplies the algae grid's growthRate for cells in this biome. */
    public double foodGrowthMultiplier = 1.0;

    /** Steady push (world units/sim-second²) applied to fish in this biome — SPEC.md §4.9 "current". */
    public double currentX = 0.0;
    public double currentY = 0.0;

    /** Hue [0,1] for rendering and future camouflage (SPEC.md §4.8) — how visible a matching-hued fish is here. */
    public float backgroundHue = 0.55f;

    public void validate() {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("biome id must not be empty");
        }
        if (light < 0) {
            throw new IllegalArgumentException("biome " + id + ": light must not be negative, was " + light);
        }
        if (foodGrowthMultiplier < 0) {
            throw new IllegalArgumentException(
                "biome " + id + ": foodGrowthMultiplier must not be negative, was " + foodGrowthMultiplier);
        }
        if (backgroundHue < 0 || backgroundHue > 1) {
            throw new IllegalArgumentException(
                "biome " + id + ": backgroundHue must be within [0, 1], was " + backgroundHue);
        }
    }
}
