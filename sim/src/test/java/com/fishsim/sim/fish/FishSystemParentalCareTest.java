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

/** SPEC.md §5.3 Behavior: "Parental care — guards eggs, raising survival," Milestone 22. */
class FishSystemParentalCareTest {

    private static final double WORLD_SIZE = 200.0;

    private static Environment neutralEnvironment() {
        EnvironmentConfig envConfig = new EnvironmentConfig();
        Biome biome = new Biome(envConfig.biomes.get(0));
        BiomeMap map = BiomeMap.uniform(biome, WORLD_SIZE, WORLD_SIZE);
        return new Environment(map, new BarrierSet(envConfig.barriers), envConfig);
    }

    private static AlgaeConfig richAlgaeConfig() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.growthRate = 0;
        algaeConfig.spreadRate = 0;
        algaeConfig.initialFillFraction = 1.0;
        algaeConfig.maxEnergyPerCell = 1000.0;
        return algaeConfig;
    }

    /** Reproduces a fish with the given parentalCare once (asexual, guaranteed) and returns [parentEnergyAfter, firstChildEnergy]. */
    private static double[] reproduceOnceAndMeasure(float parentalCare) {
        AlgaeConfig algaeConfig = richAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        fishConfig.minCarnivoryToHunt = 2.0;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] genes = GeneRegistry.STANDARD.defaults();
        genes[GeneRegistry.PARENTAL_CARE_INDEX] = parentalCare;
        genes[GeneRegistry.SEXUAL_REPRODUCTION_TENDENCY_INDEX] = 0f; // asexual only, guaranteed reproduction
        genes[GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX] = 5f; // trivially satisfied
        genes[GeneRegistry.CLUTCH_SIZE_INDEX] = 1f; // exactly one offspring, simpler to measure

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 50.0, new Genome(genes));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        int tick = 0;
        while (fish.count() < 2 && tick < 50) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, tick);
            tick++;
        }

        assertEquals(2, fish.count(), "the parent should have reproduced within 50 ticks");
        return new double[]{fish.energy(0), fish.energy(1)};
    }

    @Test
    void higherParentalCareGivesOffspringMoreStartingEnergy() {
        double[] noCare = reproduceOnceAndMeasure(0f);
        double[] fullCare = reproduceOnceAndMeasure(1f);

        assertTrue(fullCare[1] > noCare[1],
            "an offspring born to a parentalCare=1 parent should start with more energy than one born to a parentalCare=0 parent: "
                + "noCare=" + noCare[1] + " fullCare=" + fullCare[1]);
    }

    @Test
    void higherParentalCareCostsTheParentMoreEnergyThanNoCare() {
        // Compare the parent's energy right after the SAME reproduction event completes, not
        // across separate runs where different pre-reproduction ticks of eating could confound it.
        double noCareParentEnergy = reproduceOnceAndMeasure(0f)[0];
        double fullCareParentEnergy = reproduceOnceAndMeasure(1f)[0];

        assertTrue(fullCareParentEnergy < noCareParentEnergy,
            "a parentalCare=1 parent should end up with less energy after reproducing than a parentalCare=0 parent, given the same "
                + "abundant food: noCare=" + noCareParentEnergy + " fullCare=" + fullCareParentEnergy);
    }
}
