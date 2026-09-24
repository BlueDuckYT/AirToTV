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

/** SPEC.md §5.3 Senses: "Lateral line sensitivity — detect nearby movement in any light," Milestone 24. */
class FishSystemLateralLineTest {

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

    /**
     * A predator placed just beyond a modest fleeDistance's own reach, but within reach once
     * lateralLineSensitivity extends it. The prey should only flee once the extension is present.
     */
    @Test
    void lateralLineSensitivityExtendsTheFleeDistanceRadius() {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        // minCarnivoryToHunt stays at its default (0.1) — the predator's dietPosition=1.0 needs to
        // clear it for nearestThreat's own predicate to recognize it as a threat at all. huntRadius
        // (40, default) is still well under the 70-unit starting gap, so no real attack can land.
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        // fleeDistance=30 alone doesn't reach a threat 70 units away; +lateralLineRadiusBonus(60)*1
        // extends the radius to 90, comfortably past it.
        double gapWithoutLateralLine = runAndGetFinalGap(fishConfig, geneticsConfig, algaeConfig, environment, 0f);
        double gapWithLateralLine = runAndGetFinalGap(fishConfig, geneticsConfig, algaeConfig, environment, 1f);

        assertTrue(gapWithLateralLine > gapWithoutLateralLine + 5.0,
            "a fish with lateralLineSensitivity=1 should detect and flee from a threat that one with 0 doesn't notice: "
                + "without=" + gapWithoutLateralLine + " with=" + gapWithLateralLine);
    }

    private static double runAndGetFinalGap(FishConfig fishConfig, GeneticsConfig geneticsConfig, AlgaeConfig algaeConfig,
                                             Environment environment, float lateralLineSensitivity) {
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);

        float[] preyGenes = GeneRegistry.STANDARD.defaults();
        preyGenes[GeneRegistry.FLEE_DISTANCE_INDEX] = 30f;
        preyGenes[GeneRegistry.LATERAL_LINE_SENSITIVITY_INDEX] = lateralLineSensitivity;
        preyGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 0f;
        preyGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;

        float[] predatorGenes = GeneRegistry.STANDARD.defaults();
        predatorGenes[GeneRegistry.DIET_POSITION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 1.5f;
        predatorGenes[GeneRegistry.FLEE_DISTANCE_INDEX] = 0f;
        predatorGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(150, 150, 20.0, new Genome(preyGenes)); // index 0: prey
        fish.spawn(220, 150, 200.0, new Genome(predatorGenes)); // index 1: predator, 70 units away

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < 15; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, t);
        }
        return Math.hypot(fish.x(0) - fish.x(1), fish.y(0) - fish.y(1));
    }

    @Test
    void lateralLineSensitivityWithNoFleeDistanceHasNoEffect() {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        // fleeDistance stays at its own default (0) — lateralLineSensitivity alone shouldn't
        // trigger fleeing, since nearestThreat is only ever called when fleeDistance > 0.
        float[] preyGenes = GeneRegistry.STANDARD.defaults();
        preyGenes[GeneRegistry.LATERAL_LINE_SENSITIVITY_INDEX] = 1f;
        preyGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 0f;
        preyGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;

        float[] predatorGenes = GeneRegistry.STANDARD.defaults();
        predatorGenes[GeneRegistry.DIET_POSITION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 1.5f;
        predatorGenes[GeneRegistry.FLEE_DISTANCE_INDEX] = 0f;
        predatorGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(150, 150, 20.0, new Genome(preyGenes));
        fish.spawn(220, 150, 200.0, new Genome(predatorGenes));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        system.step(fish, algae(algaeConfig), algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, 0);

        assertEquals(0.0, fish.vx(0), 1e-9, "with fleeDistance=0, lateralLineSensitivity alone should produce no flee steering");
        assertEquals(0.0, fish.vy(0), 1e-9, "with fleeDistance=0, lateralLineSensitivity alone should produce no flee steering");
    }

    private static AlgaeGrid algae(AlgaeConfig algaeConfig) {
        return new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
    }

    @Test
    void higherLateralLineSensitivityCostsMoreEnergyPerTickThanLower() {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        fishConfig.minCarnivoryToHunt = 2.0;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        double energyAtZero = runOneTick(fishConfig, geneticsConfig, algaeConfig, environment, 0f);
        double energyAtMax = runOneTick(fishConfig, geneticsConfig, algaeConfig, environment, 1f);

        assertTrue(energyAtMax < energyAtZero,
            "a fish with lateralLineSensitivity=1 should lose more energy per tick than one with 0: "
                + "zero=" + energyAtZero + " max=" + energyAtMax);
    }

    private static double runOneTick(FishConfig fishConfig, GeneticsConfig geneticsConfig, AlgaeConfig algaeConfig,
                                      Environment environment, float lateralLineValue) {
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        float[] genes = GeneRegistry.STANDARD.defaults();
        genes[GeneRegistry.LATERAL_LINE_SENSITIVITY_INDEX] = lateralLineValue;
        genes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 20.0, new Genome(genes));
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 1);
        return fish.energy(0);
    }
}
