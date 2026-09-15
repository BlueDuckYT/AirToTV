package com.fishsim.sim.ecology;

import com.fishsim.sim.config.AlgaeConfig;
import com.fishsim.sim.config.BiomeSpec;
import com.fishsim.sim.config.EnvironmentConfig;
import com.fishsim.sim.environment.BarrierSet;
import com.fishsim.sim.environment.Biome;
import com.fishsim.sim.environment.BiomeMap;
import com.fishsim.sim.environment.Environment;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlgaeGridEnvironmentTest {

    @Test
    void growthIsScaledByBiomeFoodMultiplier() {
        AlgaeConfig config = new AlgaeConfig();
        config.growthRate = 1.0;
        config.spreadRate = 0;
        config.initialFillFraction = 0;
        config.maxEnergyPerCell = 100.0;

        BiomeSpec richBiome = new BiomeSpec();
        richBiome.foodGrowthMultiplier = 3.0;
        Biome biome = new Biome(richBiome);
        BiomeMap map = BiomeMap.uniform(biome, 100, 100);
        Environment environment = new Environment(map, new BarrierSet(new EnvironmentConfig().barriers), new EnvironmentConfig());

        AlgaeGrid grid = new AlgaeGrid(100, 100, config);
        grid.step(config, environment);

        // One tick of growthRate * multiplier * (1 - 0/max) = 1.0 * 3.0 = 3.0
        assertEquals(3.0, grid.energyAt(0, 0), 1e-9);
    }

    @Test
    void biomeAwareStepStillConservesTotalDuringDiffusion() {
        AlgaeConfig config = new AlgaeConfig();
        config.growthRate = 0;
        config.spreadRate = 0.2;
        config.initialFillFraction = 0.5;
        config.maxEnergyPerCell = 100.0;

        Biome biome = new Biome(new BiomeSpec());
        BiomeMap map = BiomeMap.uniform(biome, 50, 50);
        Environment environment = new Environment(map, new BarrierSet(new EnvironmentConfig().barriers), new EnvironmentConfig());

        AlgaeGrid grid = new AlgaeGrid(50, 50, config);
        grid.consume(0, 0, 30.0); // create a gradient for diffusion to act on
        double before = grid.totalEnergy();

        for (int i = 0; i < 20; i++) {
            grid.step(config, environment);
        }

        assertTrue(Math.abs(grid.totalEnergy() - before) < 1e-6);
    }
}
