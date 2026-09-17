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

/** SPEC.md §5.3 Behavior: "Hunting style — ambush vs pursuit," Milestone 20. */
class FishSystemHuntingStyleTest {

    private static final double WORLD_SIZE = 300.0;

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

    private static FishPopulation predatorAndStationaryPrey(float huntingStyle) {
        float[] predatorGenes = GeneRegistry.STANDARD.defaults();
        predatorGenes[GeneRegistry.DIET_POSITION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 2f;
        predatorGenes[GeneRegistry.HUNTING_STYLE_INDEX] = huntingStyle;
        predatorGenes[GeneRegistry.AGGRESSION_INDEX] = 0f; // isolate movement from attemptAttack entirely
        predatorGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;

        float[] preyGenes = GeneRegistry.STANDARD.defaults();
        preyGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;
        preyGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 0f; // can't itself be mistaken for a threat

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 150, 20.0, new Genome(predatorGenes)); // index 0: predator
        fish.spawn(160, 150, 20.0, new Genome(preyGenes)); // index 1: prey, 60 units away
        return fish;
    }

    @Test
    void aPursuitHunterClosesDistanceOnPreyThatAnAmbushHunterDoesNot() {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        fishConfig.huntRadius = 100; // prey at distance 60 is within range
        fishConfig.minCarnivoryToHunt = 0.1;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        double ambushGap = runAndGetFinalGap(fishConfig, geneticsConfig, algaeConfig, environment, 0f);
        double pursuitGap = runAndGetFinalGap(fishConfig, geneticsConfig, algaeConfig, environment, 1f);

        assertTrue(pursuitGap < ambushGap - 5.0,
            "a huntingStyle=1 predator should close distance on prey that a huntingStyle=0 (ambush) predator leaves alone: "
                + "ambush=" + ambushGap + " pursuit=" + pursuitGap);
    }

    private static double runAndGetFinalGap(FishConfig fishConfig, GeneticsConfig geneticsConfig, AlgaeConfig algaeConfig,
                                             Environment environment, float huntingStyle) {
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        FishPopulation fish = predatorAndStationaryPrey(huntingStyle);
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < 20; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, t);
        }
        return Math.hypot(fish.x(0) - fish.x(1), fish.y(0) - fish.y(1));
    }

    @Test
    void pursuingCostsMoreMovementEnergyThanAmbushing() {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.huntRadius = 100;
        fishConfig.minCarnivoryToHunt = 0.1;
        GeneticsConfig geneticsConfig = new GeneticsConfig();
        // movementCostCoefficient stays at its default (nonzero) here — the whole point is to
        // measure the emergent movement cost of actually closing distance.

        double ambushEnergy = runAndGetFinalEnergy(fishConfig, geneticsConfig, algaeConfig, environment, 0f);
        double pursuitEnergy = runAndGetFinalEnergy(fishConfig, geneticsConfig, algaeConfig, environment, 1f);

        assertTrue(pursuitEnergy < ambushEnergy,
            "a pursuing predator should spend more energy on movement than an ambush predator that stays put: "
                + "ambush=" + ambushEnergy + " pursuit=" + pursuitEnergy);
    }

    private static double runAndGetFinalEnergy(FishConfig fishConfig, GeneticsConfig geneticsConfig, AlgaeConfig algaeConfig,
                                                Environment environment, float huntingStyle) {
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        FishPopulation fish = predatorAndStationaryPrey(huntingStyle);
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < 20; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, t);
        }
        return fish.energy(0);
    }
}
