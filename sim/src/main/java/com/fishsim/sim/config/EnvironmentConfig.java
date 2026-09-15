package com.fishsim.sim.config;

import java.util.ArrayList;
import java.util.List;

/**
 * Biomes, barriers, and the depth gradient (SPEC.md §4.9). {@code y} is world "depth": 0 is the
 * shallow/surface edge, {@code worldHeight} is the deep edge — purely a simulation convention,
 * independent of how the renderer orients the camera.
 *
 * Defaults to a single uniform biome and no map image, so {@code new SimConfig()} works with no
 * filesystem access — every existing unit test constructs one bare. {@code mapImage} is only
 * used (and only then does {@code World} touch the filesystem) when explicitly set, as
 * {@code configs/default.json} does.
 */
public final class EnvironmentConfig {

    /**
     * Path (relative to the working directory, same resolution rules as config files —
     * see {@code ConfigLocator} in {@code core}) to a PNG whose pixel colors are matched against
     * {@link #biomes}' {@code mapColor} (SPEC.md §4.9: "a PNG where colors map to biomes"). The
     * image's own pixel dimensions become the biome grid's resolution — a bigger image gives
     * finer-grained regions, independent of the algae grid's own cell size. {@code null}/empty
     * means "no map, use {@link #biomes}' first entry everywhere."
     */
    public String mapImage = null;

    public List<BiomeSpec> biomes = new ArrayList<>(List.of(defaultBiome()));
    public List<BarrierSpec> barriers = new ArrayList<>();

    /** Fraction of light lost per world unit of depth (exponential attenuation, Beer-Lambert-ish). */
    public double lightAttenuationPerUnitDepth = 0.0015;

    /** Degrees lost per world unit of depth (linear). */
    public double temperatureDropPerUnitDepth = 0.01;

    private static BiomeSpec defaultBiome() {
        BiomeSpec biome = new BiomeSpec();
        biome.id = "default";
        biome.mapColor = "#2a6f97";
        biome.temperature = 15.0; // matches GeneRegistry.OPTIMAL_TEMPERATURE_INDEX's default
        biome.light = 1.0;
        biome.foodGrowthMultiplier = 1.0;
        biome.backgroundHue = 0.55f;
        return biome;
    }

    public void validate() {
        if (biomes.isEmpty()) {
            throw new IllegalArgumentException("environment.biomes must define at least one biome");
        }
        for (BiomeSpec biome : biomes) {
            biome.validate();
        }
        for (BarrierSpec barrier : barriers) {
            barrier.validate();
        }
        if (lightAttenuationPerUnitDepth < 0) {
            throw new IllegalArgumentException("environment.lightAttenuationPerUnitDepth must not be negative");
        }
    }
}
