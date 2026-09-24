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

/** SPEC.md §5.3 Senses: "Color discrimination — see through camouflage," Milestone 23. */
class FishSystemColorDiscriminationTest {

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

    /**
     * A predator with high color discrimination should reliably catch a camouflaged (contrast
     * exists but is subtle) prey that a low-discrimination predator, with identical detection
     * odds otherwise, fails to notice in the same number of ticks.
     */
    @Test
    void higherColorDiscriminationDetectsCamouflagedPreyMoreOften() {
        double lowDiscriminationCatchRate = runManyTrialsAndCountCatches(0.5f);
        double highDiscriminationCatchRate = runManyTrialsAndCountCatches(2.0f);

        assertTrue(highDiscriminationCatchRate > lowDiscriminationCatchRate,
            "a predator with colorDiscrimination=2.0 should catch camouflaged prey more often than one with 0.5, over many trials: "
                + "low=" + lowDiscriminationCatchRate + " high=" + highDiscriminationCatchRate);
    }

    private static double runManyTrialsAndCountCatches(float colorDiscrimination) {
        int caught = 0;
        int trials = 40;
        for (int seed = 0; seed < trials; seed++) {
            if (predatorCaughtPrey(colorDiscrimination, seed)) {
                caught++;
            }
        }
        return caught / (double) trials;
    }

    private static boolean predatorCaughtPrey(float colorDiscrimination, int seed) {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        fishConfig.baseDetectionChance = 0.05; // low base, so the contrast term (scaled by the gene) dominates
        fishConfig.contrastDetectionWeight = 0.6;
        fishConfig.preferenceDetectionWeight = 0;
        fishConfig.preySizePreferenceDetectionWeight = 0;
        fishConfig.baseCatchChance = 1.0; // isolate detection from the catch roll
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] predatorGenes = GeneRegistry.STANDARD.defaults();
        predatorGenes[GeneRegistry.DIET_POSITION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 1.5f;
        predatorGenes[GeneRegistry.AGGRESSION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;
        predatorGenes[GeneRegistry.COLOR_DISCRIMINATION_INDEX] = colorDiscrimination;

        float[] preyGenes = GeneRegistry.STANDARD.defaults();
        preyGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 0f;
        preyGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;
        preyGenes[GeneRegistry.BODY_HUE_INDEX] = 0.6f; // some contrast against backgroundHue (0.55 default) but subtle

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 20.0, new Genome(predatorGenes));
        fish.spawn(105, 100, 20.0, new Genome(preyGenes));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(seed);
        for (int t = 0; t < 10 && fish.count() > 1; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, t);
        }
        return fish.count() == 1;
    }

    @Test
    void aboveDefaultColorDiscriminationCostsMoreEnergyThanTheDefault() {
        double energyAtDefault = runOneTick(1.0f);
        double energyAboveDefault = runOneTick(2.0f);

        assertTrue(energyAboveDefault < energyAtDefault,
            "a fish with colorDiscrimination=2.0 should lose more energy per tick than one at the neutral default of 1.0: "
                + "default=" + energyAtDefault + " above=" + energyAboveDefault);
    }

    @Test
    void belowDefaultColorDiscriminationCostsNothingExtra() {
        double energyAtDefault = runOneTick(1.0f);
        double energyBelowDefault = runOneTick(0.5f);

        assertEquals(energyAtDefault, energyBelowDefault, 1e-9,
            "only the portion of colorDiscrimination ABOVE the neutral default should be taxed — below it should cost the same as at it");
    }

    private static double runOneTick(float colorDiscriminationValue) {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        fishConfig.minCarnivoryToHunt = 2.0;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        float[] genes = GeneRegistry.STANDARD.defaults();
        genes[GeneRegistry.COLOR_DISCRIMINATION_INDEX] = colorDiscriminationValue;
        genes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 20.0, new Genome(genes));
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 1);
        return fish.energy(0);
    }
}
