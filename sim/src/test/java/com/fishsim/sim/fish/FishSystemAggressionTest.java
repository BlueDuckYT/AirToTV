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

/** SPEC.md §5.3 Behavior: "Aggression — likelihood to attack/chase," Milestone 15. */
class FishSystemAggressionTest {

    private static final double WORLD_SIZE = 200.0;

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

    /** A guaranteed catch: predator overwhelmingly favored on detection and catch chance. */
    private static FishConfig guaranteedCatchFishConfig() {
        FishConfig config = new FishConfig();
        config.wanderWeight = 0;
        config.movementCostCoefficient = 0;
        config.baseDetectionChance = 1.0;
        config.baseCatchChance = 1.0;
        config.attackAttemptEnergyCost = 0;
        config.failedAttackInjuryCost = 0;
        return config;
    }

    @Test
    void zeroAggressionNeverAttemptsAnAttackEvenWithPreyInRange() {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = guaranteedCatchFishConfig();
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] predatorGenes = GeneRegistry.STANDARD.defaults();
        predatorGenes[GeneRegistry.DIET_POSITION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 1.5f;
        predatorGenes[GeneRegistry.AGGRESSION_INDEX] = 0f;
        predatorGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f; // no reproduction confound over this test's 30 ticks

        float[] preyGenes = GeneRegistry.STANDARD.defaults();
        preyGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 0f;
        preyGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 20.0, new Genome(predatorGenes));
        fish.spawn(105, 100, 20.0, new Genome(preyGenes));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < 30; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, t);
        }

        assertEquals(2, fish.count(), "a predator with aggression=0 should never attempt an attack, even with a guaranteed catch available");
    }

    @Test
    void highAggressionReliablyCatchesNearbyPrey() {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = guaranteedCatchFishConfig();
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] predatorGenes = GeneRegistry.STANDARD.defaults();
        predatorGenes[GeneRegistry.DIET_POSITION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 1.5f;
        predatorGenes[GeneRegistry.AGGRESSION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f; // no reproduction confound

        float[] preyGenes = GeneRegistry.STANDARD.defaults();
        preyGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 0f;
        preyGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 20.0, new Genome(predatorGenes));
        fish.spawn(105, 100, 20.0, new Genome(preyGenes));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < 5 && fish.count() > 1; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, t);
        }

        assertEquals(1, fish.count(), "a predator with aggression=1 and a guaranteed catch should eat the nearby prey within a few ticks");
    }

    @Test
    void everyAttackAttemptCostsEnergyEvenOnASuccessfulCatch() {
        // A successful catch also gains energy from eating, which would swamp a naive
        // before/after comparison — instead compare two otherwise-identical successful catches,
        // one with the attempt cost and one without, isolating just that cost's effect.
        double energyWithCost = runOneGuaranteedCatchAndGetPredatorEnergy(2.0);
        double energyWithoutCost = runOneGuaranteedCatchAndGetPredatorEnergy(0.0);

        assertTrue(energyWithCost < energyWithoutCost - 1.9,
            "attackAttemptEnergyCost should be charged even on a successful catch: withCost=" + energyWithCost
                + " withoutCost=" + energyWithoutCost);
    }

    private static double runOneGuaranteedCatchAndGetPredatorEnergy(double attackAttemptEnergyCost) {
        FishConfig fishConfig = guaranteedCatchFishConfig();
        fishConfig.attackAttemptEnergyCost = attackAttemptEnergyCost;

        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] predatorGenes = GeneRegistry.STANDARD.defaults();
        predatorGenes[GeneRegistry.DIET_POSITION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 1.5f;
        predatorGenes[GeneRegistry.AGGRESSION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f; // no reproduction confound

        float[] preyGenes = GeneRegistry.STANDARD.defaults();
        preyGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 0f;
        preyGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 50.0, new Genome(predatorGenes));
        fish.spawn(105, 100, 20.0, new Genome(preyGenes));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 0);

        assertEquals(1, fish.count(), "the guaranteed catch should have succeeded, removing the prey");
        return fish.energy(0);
    }

    @Test
    void aFailedCatchCostsExtraInjuryEnergyOnTopOfTheAttemptCost() {
        FishConfig fishConfig = guaranteedCatchFishConfig();
        fishConfig.baseCatchChance = 0.0; // guarantee the catch fails
        fishConfig.attackAttemptEnergyCost = 1.0;
        fishConfig.failedAttackInjuryCost = 5.0;

        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] predatorGenes = GeneRegistry.STANDARD.defaults();
        predatorGenes[GeneRegistry.DIET_POSITION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 1.5f;
        predatorGenes[GeneRegistry.AGGRESSION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f; // no reproduction confound

        float[] preyGenes = GeneRegistry.STANDARD.defaults();
        preyGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 0f;
        preyGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 50.0, new Genome(predatorGenes));
        fish.spawn(105, 100, 20.0, new Genome(preyGenes));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        double energyBefore = fish.energy(0);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 0);

        assertEquals(2, fish.count(), "the catch should have failed (baseCatchChance=0), so the prey should still be alive");
        double energyLost = energyBefore - fish.energy(0);
        assertTrue(energyLost >= 6.0,
            "a failed attack should cost at least attemptCost(1.0) + injuryCost(5.0) = 6.0, plus ordinary upkeep: lost=" + energyLost);
    }

}
