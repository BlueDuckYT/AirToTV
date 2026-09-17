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

/** SPEC.md §5.3 Physiology: "Fat storage capacity — survives famine," Milestone 16. */
class FishSystemFatStorageTest {

    private static final double WORLD_SIZE = 200.0;

    private static Environment neutralEnvironment() {
        EnvironmentConfig envConfig = new EnvironmentConfig();
        Biome biome = new Biome(envConfig.biomes.get(0));
        BiomeMap map = BiomeMap.uniform(biome, WORLD_SIZE, WORLD_SIZE);
        return new Environment(map, new BarrierSet(envConfig.barriers), envConfig);
    }

    private static FishConfig richFishConfig() {
        FishConfig config = new FishConfig();
        config.wanderWeight = 0;
        config.movementCostCoefficient = 0;
        // eatRate is divided by dt=1/30 downstream (eatRate * mass^0.75 * dt), so this needs to be
        // huge to actually exceed any cap this test uses within a single tick.
        config.eatRate = 100_000.0;
        config.digestionEfficiency = 1.0;
        config.minCarnivoryToHunt = 2.0; // no predation confound
        config.baseFatStorageCapacity = 100.0;
        return config;
    }

    private static AlgaeConfig richAlgaeConfig() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.growthRate = 0;
        algaeConfig.spreadRate = 0;
        algaeConfig.maxEnergyPerCell = 100000.0;
        algaeConfig.initialFillFraction = 1.0;
        return algaeConfig;
    }

    @Test
    void energyIsClampedToTheFatStorageCap() {
        AlgaeConfig algaeConfig = richAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = richFishConfig();
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] genes = GeneRegistry.STANDARD.defaults();
        genes[GeneRegistry.FAT_STORAGE_CAPACITY_INDEX] = 1f; // cap = baseFatStorageCapacity * 1.0 = 100
        genes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f; // no reproduction confound

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 20.0, new Genome(genes)); // well-fed already, and about to eat a huge amount

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 0);

        assertTrue(fish.energy(0) <= 100.0 + 1e-6,
            "energy should never exceed baseFatStorageCapacity * fatStorageCapacity (100): got " + fish.energy(0));
        assertTrue(fish.energy(0) > 90.0, "the fish should be at or very near its cap after eating far more than it can store: got " + fish.energy(0));
    }

    @Test
    void higherFatStorageCapacityAllowsStoringMoreEnergy() {
        AlgaeConfig algaeConfig = richAlgaeConfig();
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = richFishConfig();
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        double lowCapFinalEnergy = runOneTickAndGetEnergy(fishConfig, geneticsConfig, algaeConfig, environment, 0.5f);
        double highCapFinalEnergy = runOneTickAndGetEnergy(fishConfig, geneticsConfig, algaeConfig, environment, 2f);

        assertTrue(highCapFinalEnergy > lowCapFinalEnergy,
            "a fish with fatStorageCapacity=2 should be able to store more than one with 0.5, given unlimited food: "
                + "low=" + lowCapFinalEnergy + " high=" + highCapFinalEnergy);
        assertEquals(50.0, lowCapFinalEnergy, 1.0, "fatStorageCapacity=0.5 should cap around baseFatStorageCapacity(100) * 0.5 = 50");
        assertEquals(200.0, highCapFinalEnergy, 1.0, "fatStorageCapacity=2 should cap around baseFatStorageCapacity(100) * 2 = 200");
    }

    private static double runOneTickAndGetEnergy(FishConfig fishConfig, GeneticsConfig geneticsConfig, AlgaeConfig algaeConfig,
                                                   Environment environment, float fatStorageCapacityValue) {
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        float[] genes = GeneRegistry.STANDARD.defaults();
        genes[GeneRegistry.FAT_STORAGE_CAPACITY_INDEX] = fatStorageCapacityValue;
        genes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 20.0, new Genome(genes));
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 0);
        return fish.energy(0);
    }

    @Test
    void aboveDefaultFatStorageCapacityCostsMoreEnergyPerTickThanTheDefault() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0;
        algaeConfig.growthRate = 0; // no food at all - isolates the fat-storage tax from eating
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        fishConfig.minCarnivoryToHunt = 2.0;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        double energyAtDefault = runNoFoodTick(fishConfig, geneticsConfig, algaeConfig, environment, 1.0f);
        double energyAboveDefault = runNoFoodTick(fishConfig, geneticsConfig, algaeConfig, environment, 2.0f);

        assertTrue(energyAboveDefault < energyAtDefault,
            "a fish with fatStorageCapacity=2.0 should lose more energy per tick than one at the neutral default of 1.0: "
                + "default=" + energyAtDefault + " above=" + energyAboveDefault);
    }

    private static double runNoFoodTick(FishConfig fishConfig, GeneticsConfig geneticsConfig, AlgaeConfig algaeConfig,
                                         Environment environment, float fatStorageCapacityValue) {
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        float[] genes = GeneRegistry.STANDARD.defaults();
        genes[GeneRegistry.FAT_STORAGE_CAPACITY_INDEX] = fatStorageCapacityValue;
        genes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 20.0, new Genome(genes));
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 1);
        return fish.energy(0);
    }
}
