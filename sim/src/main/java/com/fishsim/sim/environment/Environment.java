package com.fishsim.sim.environment;

import com.fishsim.sim.config.EnvironmentConfig;

/**
 * Facade combining the biome map, depth gradient, and barriers (SPEC.md §4.9) — the single thing
 * {@code FishSystem}/{@code AlgaeGrid}/rendering query for "what is it like at this point".
 *
 * {@code y} is depth: 0 is shallow/surface, increasing y is deeper — see {@link EnvironmentConfig}.
 */
public final class Environment {

    private final BiomeMap biomeMap;
    private final BarrierSet barriers;
    private final EnvironmentConfig config;

    public Environment(BiomeMap biomeMap, BarrierSet barriers, EnvironmentConfig config) {
        this.biomeMap = biomeMap;
        this.barriers = barriers;
        this.config = config;
    }

    public Biome biomeAt(double x, double y) {
        return biomeMap.biomeAt(x, y);
    }

    /** Linear drop from the biome's base temperature with depth. */
    public double temperatureAt(double x, double y) {
        return biomeAt(x, y).temperature - config.temperatureDropPerUnitDepth * y;
    }

    /** Exponential (Beer-Lambert-like) attenuation of the biome's base light with depth. */
    public double lightAt(double x, double y) {
        return biomeAt(x, y).light * Math.exp(-config.lightAttenuationPerUnitDepth * y);
    }

    public double currentXAt(double x, double y) {
        return biomeAt(x, y).currentX;
    }

    public double currentYAt(double x, double y) {
        return biomeAt(x, y).currentY;
    }

    public double algaeGrowthMultiplierAt(double x, double y) {
        return biomeAt(x, y).foodGrowthMultiplier;
    }

    public boolean blocksMovement(double x, double y) {
        return barriers.blocks(x, y);
    }

    public BarrierSet barriers() {
        return barriers;
    }

    public BiomeMap biomeMap() {
        return biomeMap;
    }
}
