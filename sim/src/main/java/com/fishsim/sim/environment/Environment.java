package com.fishsim.sim.environment;

import com.fishsim.sim.config.EnvironmentConfig;

/**
 * Facade combining the biome map, depth gradient, and barriers (SPEC.md §4.9) — the single thing
 * {@code FishSystem}/{@code AlgaeGrid}/rendering query for "what is it like at this point".
 *
 * {@code y} is depth: 0 is shallow/surface, increasing y is deeper — see {@link EnvironmentConfig}.
 *
 * {@link #globalTemperatureOffset}/{@link #globalGrowthMultiplier} (Milestone 10) and {@link
 * #globalLightMultiplier} (Milestone 21) let {@code com.fishsim.sim.events.EventScheduler} layer
 * seasons, gradual climate shift, a day/night cycle, and scripted food booms/crashes (SPEC.md
 * §4.9) on top of every biome's own static values, without {@code FishSystem}/{@code AlgaeGrid}
 * needing to know events exist at all — they just keep calling {@link #temperatureAt}/{@link
 * #algaeGrowthMultiplierAt}/{@link #lightAt} exactly as before. All three default to the neutral
 * value (0 offset, 1.0x multiplier), so a config/test that never touches events sees identical
 * behavior to before these fields existed.
 */
public final class Environment {

    private final BiomeMap biomeMap;
    private final BarrierSet barriers;
    private final EnvironmentConfig config;

    private double globalTemperatureOffset = 0;
    private double globalGrowthMultiplier = 1.0;
    private double globalLightMultiplier = 1.0;

    public Environment(BiomeMap biomeMap, BarrierSet barriers, EnvironmentConfig config) {
        this.biomeMap = biomeMap;
        this.barriers = barriers;
        this.config = config;
    }

    public Biome biomeAt(double x, double y) {
        return biomeMap.biomeAt(x, y);
    }

    /** Linear drop from the biome's base temperature with depth, plus any active seasonal/climate-shift offset. */
    public double temperatureAt(double x, double y) {
        return biomeAt(x, y).temperature - config.temperatureDropPerUnitDepth * y + globalTemperatureOffset;
    }

    /** Exponential (Beer-Lambert-like) attenuation of the biome's base light with depth, plus any active day/night cycle. */
    public double lightAt(double x, double y) {
        return biomeAt(x, y).light * Math.exp(-config.lightAttenuationPerUnitDepth * y) * globalLightMultiplier;
    }

    public double currentXAt(double x, double y) {
        return biomeAt(x, y).currentX;
    }

    public double currentYAt(double x, double y) {
        return biomeAt(x, y).currentY;
    }

    /** The biome's own multiplier, scaled by any active seasonal/scripted food boom or crash. */
    public double algaeGrowthMultiplierAt(double x, double y) {
        return biomeAt(x, y).foodGrowthMultiplier * globalGrowthMultiplier;
    }

    /** {@code EventScheduler}-only (SPEC.md §4.9): the combined seasonal + climate-shift temperature offset for this tick. */
    public void setGlobalTemperatureOffset(double offset) {
        this.globalTemperatureOffset = offset;
    }

    /** {@code EventScheduler}-only (SPEC.md §4.9): the combined seasonal + scripted-event food growth multiplier for this tick. */
    public void setGlobalGrowthMultiplier(double multiplier) {
        this.globalGrowthMultiplier = multiplier;
    }

    /** {@code EventScheduler}-only (SPEC.md §4.9, Milestone 21): the day/night cycle's light multiplier for this tick. */
    public void setGlobalLightMultiplier(double multiplier) {
        this.globalLightMultiplier = multiplier;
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
