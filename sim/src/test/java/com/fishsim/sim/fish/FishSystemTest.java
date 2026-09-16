package com.fishsim.sim.fish;

import com.fishsim.sim.config.AlgaeConfig;
import com.fishsim.sim.config.BrainConfig;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FishSystemTest {

    private static final double WORLD_SIZE = 200.0;

    // A single uniform biome, no current, no depth gradient, temperature at the registry's
    // optimalTemperature default: these tests are isolating other behaviors, so the environment
    // itself should be a no-op rather than an unrelated confound.
    private static final Environment NEUTRAL_ENVIRONMENT = neutralEnvironment(WORLD_SIZE);

    private static Environment neutralEnvironment(double worldSize) {
        EnvironmentConfig envConfig = new EnvironmentConfig();
        envConfig.lightAttenuationPerUnitDepth = 0;
        envConfig.temperatureDropPerUnitDepth = 0;
        Biome biome = new Biome(envConfig.biomes.get(0));
        BiomeMap biomeMap = BiomeMap.uniform(biome, worldSize, worldSize);
        return new Environment(biomeMap, new BarrierSet(envConfig.barriers), envConfig);
    }

    /** A default genome with one gene overridden, for isolating a single behavior under test. */
    private static Genome genomeWith(int geneIndex, float value) {
        float[] values = GeneRegistry.STANDARD.defaults();
        values[geneIndex] = value;
        return new Genome(values);
    }

    @Test
    void fishStarvesToDeathWithNoFood() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.growthRate = 0;
        algaeConfig.spreadRate = 0;
        algaeConfig.initialFillFraction = 0; // no food anywhere
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);

        FishConfig fishConfig = new FishConfig();
        fishConfig.maxAgeTicks = 1_000_000; // don't let old age confound the starvation check
        fishConfig.startingEnergy = 2.0;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        FishPopulation fish = new FishPopulation(4);
        // metabolism alone will drain this fish
        fish.spawn(WORLD_SIZE / 2, WORLD_SIZE / 2, fishConfig.startingEnergy,
            genomeWith(GeneRegistry.METABOLISM_RATE_INDEX, 0.05f));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);

        int tick = 0;
        while (fish.count() > 0 && tick < 10_000) {
            system.step(fish, algae, algaeConfig, NEUTRAL_ENVIRONMENT, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, 1);
            tick++;
        }

        assertEquals(0, fish.count(), "fish should have starved to death");
    }

    @Test
    void fishSurvivesManyTicksWithAbundantFood() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.growthRate = 5.0;
        algaeConfig.spreadRate = 0;
        algaeConfig.maxEnergyPerCell = 100.0;
        algaeConfig.initialFillFraction = 1.0;
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);

        FishConfig fishConfig = new FishConfig();
        fishConfig.maxAgeTicks = 1_000_000;
        fishConfig.startingEnergy = 20.0;
        fishConfig.eatRate = 10.0;
        fishConfig.digestionEfficiency = 0.9;
        fishConfig.movementCostCoefficient = 0.0001;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        FishPopulation fish = new FishPopulation(4);
        float[] genes = GeneRegistry.STANDARD.defaults();
        genes[GeneRegistry.METABOLISM_RATE_INDEX] = 0.001f;
        // This test isolates survival/energy-gain, not reproduction; keep the single fish from
        // spawning offspring by putting the threshold permanently out of reach. Genome doesn't
        // range-check its constructor (only mutate() clamps), so this is a legal, if unnatural,
        // genome for test isolation.
        genes[GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX] = 1_000_000f;
        fish.spawn(WORLD_SIZE / 2, WORLD_SIZE / 2, fishConfig.startingEnergy, new Genome(genes));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);

        for (int t = 0; t < 5000; t++) {
            system.step(fish, algae, algaeConfig, NEUTRAL_ENVIRONMENT, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, 1);
        }

        assertEquals(1, fish.count(), "well-fed fish should not have died (or reproduced, here)");
        assertTrue(fish.energy(0) > fishConfig.startingEnergy, "well-fed fish should have net gained energy");
    }

    @Test
    void fishNeverLeavesWorldBounds() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);

        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 500; // aggressive wandering to press against the walls
        fishConfig.maxAcceleration = 1000;
        fishConfig.maxSpeed = 200;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(5, 5, fishConfig.startingEnergy, Genome.defaults(GeneRegistry.STANDARD)); // start near a corner

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(42);

        for (int t = 0; t < 2000 && fish.count() > 0; t++) {
            system.step(fish, algae, algaeConfig, NEUTRAL_ENVIRONMENT, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, 1);
            if (fish.count() > 0) {
                assertTrue(fish.x(0) >= 0 && fish.x(0) <= WORLD_SIZE, "x out of bounds: " + fish.x(0));
                assertTrue(fish.y(0) >= 0 && fish.y(0) <= WORLD_SIZE, "y out of bounds: " + fish.y(0));
            }
        }
    }

    @Test
    void wellFedFishReproducesAndOffspringInheritMutatedGenes() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.growthRate = 5.0;
        algaeConfig.spreadRate = 0;
        algaeConfig.maxEnergyPerCell = 100.0;
        algaeConfig.initialFillFraction = 1.0;
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);

        FishConfig fishConfig = new FishConfig();
        fishConfig.maxAgeTicks = 1_000_000;
        fishConfig.startingEnergy = 20.0;
        fishConfig.eatRate = 10.0;
        fishConfig.digestionEfficiency = 0.9;
        fishConfig.movementCostCoefficient = 0.0001;
        GeneticsConfig geneticsConfig = new GeneticsConfig();
        geneticsConfig.mutationRate = 1.0; // every gene mutates every reproduction, for a visible effect

        FishPopulation fish = new FishPopulation(4);
        float[] genes = GeneRegistry.STANDARD.defaults();
        genes[GeneRegistry.METABOLISM_RATE_INDEX] = 0.001f;
        genes[GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX] = 15f;
        genes[GeneRegistry.CLUTCH_SIZE_INDEX] = 2f;
        genes[GeneRegistry.EGG_ENERGY_INDEX] = 3f;
        fish.spawn(WORLD_SIZE / 2, WORLD_SIZE / 2, fishConfig.startingEnergy, new Genome(genes));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(7);

        for (int t = 0; t < 500 && fish.count() < 2; t++) {
            system.step(fish, algae, algaeConfig, NEUTRAL_ENVIRONMENT, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, 1);
        }

        assertTrue(fish.count() >= 2, "well-fed fish above threshold should have reproduced");
        boolean anyOffspringDiffersFromParent = false;
        for (int i = 1; i < fish.count(); i++) {
            if (fish.genome(i).get(GeneRegistry.BODY_LENGTH_INDEX)
                != fish.genome(0).get(GeneRegistry.BODY_LENGTH_INDEX)) {
                anyOffspringDiffersFromParent = true;
            }
        }
        assertTrue(anyOffspringDiffersFromParent, "with mutationRate 1.0, some gene should have changed");
    }
}
