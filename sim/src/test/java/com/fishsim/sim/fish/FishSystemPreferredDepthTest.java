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

import static org.junit.jupiter.api.Assertions.assertTrue;

/** SPEC.md §5.3 Behavior: "Preferred depth — where the fish tends to stay," Milestone 18. */
class FishSystemPreferredDepthTest {

    private static final double WORLD_SIZE = 400.0;

    private static Environment neutralEnvironment() {
        EnvironmentConfig envConfig = new EnvironmentConfig();
        Biome biome = new Biome(envConfig.biomes.get(0));
        BiomeMap map = BiomeMap.uniform(biome, WORLD_SIZE, WORLD_SIZE);
        return new Environment(map, new BarrierSet(envConfig.barriers), envConfig);
    }

    private static AlgaeConfig noFoodAlgaeConfig() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0;
        algaeConfig.growthRate = 0;
        algaeConfig.spreadRate = 0;
        return algaeConfig;
    }

    @Test
    void fishSteersTowardItsPreferredDepth() {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        fishConfig.minCarnivoryToHunt = 2.0; // no predation confound
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] genes = GeneRegistry.STANDARD.defaults();
        genes[GeneRegistry.PREFERRED_DEPTH_INDEX] = 1f; // prefers the deep edge (y = worldHeight)
        genes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f; // no reproduction confound

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(200, 200, 20.0, new Genome(genes)); // starts at mid-depth

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < 60; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, t);
        }

        assertTrue(fish.y(0) > 210.0,
            "a fish preferring the deep edge (preferredDepth=1) should have moved measurably deeper (higher y) from its mid-depth start: finalY="
                + fish.y(0));
    }

    @Test
    void oppositeDepthPreferencesSteerInOppositeDirections() {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        fishConfig.minCarnivoryToHunt = 2.0;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        double shallowFinalY = runAndGetFinalY(fishConfig, geneticsConfig, algaeConfig, environment, 0f);
        double deepFinalY = runAndGetFinalY(fishConfig, geneticsConfig, algaeConfig, environment, 1f);

        assertTrue(shallowFinalY < deepFinalY,
            "a fish preferring the shallow edge (0) should end up shallower than one preferring the deep edge (1): "
                + "shallow=" + shallowFinalY + " deep=" + deepFinalY);
    }

    private static double runAndGetFinalY(FishConfig fishConfig, GeneticsConfig geneticsConfig, AlgaeConfig algaeConfig,
                                           Environment environment, float preferredDepthValue) {
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        float[] genes = GeneRegistry.STANDARD.defaults();
        genes[GeneRegistry.PREFERRED_DEPTH_INDEX] = preferredDepthValue;
        genes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(200, 200, 20.0, new Genome(genes));
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < 60; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, t);
        }
        return fish.y(0);
    }
}
