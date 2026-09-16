package com.fishsim.sim.fish;

import com.fishsim.sim.config.AlgaeConfig;
import com.fishsim.sim.config.BrainConfig;
import com.fishsim.sim.config.BarrierSpec;
import com.fishsim.sim.config.BiomeSpec;
import com.fishsim.sim.config.EnvironmentConfig;
import com.fishsim.sim.config.FishConfig;
import com.fishsim.sim.config.GeneticsConfig;
import com.fishsim.sim.ecology.AlgaeGrid;
import com.fishsim.sim.environment.BarrierSet;
import com.fishsim.sim.environment.Biome;
import com.fishsim.sim.environment.BiomeMap;
import com.fishsim.sim.environment.Environment;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.Genome;
import com.fishsim.sim.rng.Rng;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SPEC.md §4.9 (Milestone 5): barriers, current, and temperature actually affecting fish. */
class FishSystemEnvironmentTest {

    private static final double WORLD_SIZE = 200.0;

    @Test
    void fishCannotCrossAnActiveBarrier() {
        BarrierSpec wall = new BarrierSpec();
        wall.id = "wall";
        wall.minX = 90;
        wall.minY = 0;
        wall.maxX = 110;
        wall.maxY = WORLD_SIZE;
        EnvironmentConfig envConfig = new EnvironmentConfig();
        envConfig.barriers = List.of(wall);
        Environment environment = uniformEnvironment(envConfig);

        AlgaeConfig algaeConfig = new AlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 500; // push hard against the wall
        fishConfig.maxAcceleration = 1000;
        fishConfig.maxSpeed = 300;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(50, 50, fishConfig.startingEnergy, Genome.defaults(GeneRegistry.STANDARD)); // starts left of the wall

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(3);

        for (int t = 0; t < 3000 && fish.count() > 0; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, 1);
            if (fish.count() > 0) {
                assertTrue(fish.x(0) < 90, "fish crossed an active barrier: x=" + fish.x(0));
            }
        }
    }

    @Test
    void deactivatingTheBarrierLetsFishThrough() {
        BarrierSpec wall = new BarrierSpec();
        wall.id = "wall";
        wall.minX = 90;
        wall.minY = 0;
        wall.maxX = 110;
        wall.maxY = WORLD_SIZE;
        EnvironmentConfig envConfig = new EnvironmentConfig();
        envConfig.barriers = List.of(wall);
        Environment environment = uniformEnvironment(envConfig);
        environment.barriers().setActive("wall", false);

        AlgaeConfig algaeConfig = new AlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 500;
        fishConfig.maxAcceleration = 1000;
        fishConfig.maxSpeed = 300;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(50, 50, fishConfig.startingEnergy, Genome.defaults(GeneRegistry.STANDARD));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(3);

        boolean crossed = false;
        for (int t = 0; t < 3000 && fish.count() > 0; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, 1);
            if (fish.count() > 0 && fish.x(0) > 110) {
                crossed = true;
                break;
            }
        }
        assertTrue(crossed, "fish should be able to cross once the barrier is deactivated");
    }

    @Test
    void fishFarFromOptimalTemperatureLosesMoreEnergyThanFishAtOptimum() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0; // isolate temperature cost from eating
        algaeConfig.growthRate = 0;
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);

        BiomeSpec hotBiome = new BiomeSpec();
        hotBiome.temperature = 30.0; // registry default optimalTemperature is 15
        EnvironmentConfig envConfig = new EnvironmentConfig();
        envConfig.temperatureDropPerUnitDepth = 0; // isolate from depth
        Environment environment = uniformEnvironment(hotBiome, envConfig);

        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0; // no movement cost differences between the two fish
        fishConfig.maxAgeTicks = 1_000_000;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        FishPopulation fish = new FishPopulation(4);
        int atOptimum = fish.spawn(50, 50, 100.0, Genome.defaults(GeneRegistry.STANDARD)); // optimalTemperature = 15 = biome temp far off
        float[] matchedGenes = GeneRegistry.STANDARD.defaults();
        matchedGenes[GeneRegistry.OPTIMAL_TEMPERATURE_INDEX] = 30f; // matches the hot biome exactly
        int matched = fish.spawn(50, 50, 100.0, new Genome(matchedGenes));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);

        for (int t = 0; t < 100; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, 1);
        }

        assertTrue(fish.energy(matched) > fish.energy(atOptimum),
            "fish matched to the biome's temperature should have lost less energy: matched="
                + fish.energy(matched) + " mismatched=" + fish.energy(atOptimum));
    }

    private static Environment uniformEnvironment(EnvironmentConfig config) {
        return uniformEnvironment(new BiomeSpec(), config);
    }

    private static Environment uniformEnvironment(BiomeSpec biomeSpec, EnvironmentConfig config) {
        Biome biome = new Biome(biomeSpec);
        BiomeMap map = BiomeMap.uniform(biome, WORLD_SIZE, WORLD_SIZE);
        return new Environment(map, new BarrierSet(config.barriers), config);
    }
}
