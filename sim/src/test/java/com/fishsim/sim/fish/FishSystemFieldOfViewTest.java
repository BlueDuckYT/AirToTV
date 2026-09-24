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

/** SPEC.md §5.3 Senses: "Field of view — wider awareness, lower acuity/range at the edges," Milestone 25. */
class FishSystemFieldOfViewTest {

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
     * A prey fish with a fixed heading (achieved via an initial nudge of velocity before the
     * measured tick) and a threat directly BEHIND it. A narrow field of view shouldn't notice a
     * threat behind; a full field of view (the default) should.
     */
    @Test
    void narrowFieldOfViewMissesAThreatBehindWhileDefaultDoesNotice() {
        double gapWithDefaultFov = runAndGetFinalGap(1.0f);
        double gapWithNarrowFov = runAndGetFinalGap(0.1f);

        assertTrue(gapWithDefaultFov > gapWithNarrowFov + 2.0,
            "a fish with the default fieldOfView=1.0 should flee a threat behind it, while one with a narrow 0.1 cone facing "
                + "away from it should not: default=" + gapWithDefaultFov + " narrow=" + gapWithNarrowFov);
    }

    private static double runAndGetFinalGap(float fieldOfView) {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        fishConfig.dragRetentionPerTick = 1.0; // no velocity decay, so the initial heading nudge persists
        // preferredDepth's always-on pull (Milestone 18) defaults to worldHeight/2 = 150, exactly
        // this test's starting y — without disabling it, that force reasserts itself the moment
        // the prey drifts away from y=150 at all, confounding the flee-only measurement below.
        fishConfig.preferredDepthWeight = 0;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] preyGenes = GeneRegistry.STANDARD.defaults();
        preyGenes[GeneRegistry.FLEE_DISTANCE_INDEX] = 100f;
        preyGenes[GeneRegistry.FIELD_OF_VIEW_INDEX] = fieldOfView;
        preyGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 0f;
        preyGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;

        float[] predatorGenes = GeneRegistry.STANDARD.defaults();
        predatorGenes[GeneRegistry.DIET_POSITION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 1.5f;
        predatorGenes[GeneRegistry.FLEE_DISTANCE_INDEX] = 0f;
        predatorGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;

        FishPopulation fish = new FishPopulation(4);
        int prey = fish.spawn(150, 150, 20.0, new Genome(preyGenes));
        fish.spawn(150, 190, 200.0, new Genome(predatorGenes)); // threat 40 units in +y (behind, once facing -y)
        fish.setVelocity(prey, 0, -10); // establishes a heading of -y ("facing away" from the threat)

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < 10; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, t);
        }
        return Math.hypot(fish.x(0) - fish.x(1), fish.y(0) - fish.y(1));
    }

    @Test
    void narrowerFieldOfViewGetsALongerDetectionRangeWithinItsCone() {
        // A threat straight ahead, in the same direction the prey is already drifting (see
        // setVelocity below) — so an undetected prey (default's shorter range misses it) keeps
        // closing the distance on its own, while a prey that detects and flees (the narrow cone's
        // range bonus reaches it) pushes back against that drift, ending up LESS closed-in than
        // the undetected baseline.
        double gapWithDefaultFov = runAheadTrialAndGetFinalGap(1.0f);
        double gapWithNarrowFov = runAheadTrialAndGetFinalGap(0.05f);

        assertTrue(gapWithNarrowFov > gapWithDefaultFov + 2.0,
            "a narrow fieldOfView should detect (and flee) a distant threat straight ahead that the default's shorter range "
                + "misses, ending up farther away than the undetected baseline's free drift toward it: "
                + "default=" + gapWithDefaultFov + " narrow=" + gapWithNarrowFov);
    }

    private static double runAheadTrialAndGetFinalGap(float fieldOfView) {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        fishConfig.dragRetentionPerTick = 1.0;
        fishConfig.preferredDepthWeight = 0; // see runAndGetFinalGap's identical note
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] preyGenes = GeneRegistry.STANDARD.defaults();
        preyGenes[GeneRegistry.FLEE_DISTANCE_INDEX] = 60f; // base radius; +50% bonus at fieldOfView=0 reaches 90
        preyGenes[GeneRegistry.FIELD_OF_VIEW_INDEX] = fieldOfView;
        preyGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 0f;
        preyGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;

        float[] predatorGenes = GeneRegistry.STANDARD.defaults();
        predatorGenes[GeneRegistry.DIET_POSITION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 1.5f;
        predatorGenes[GeneRegistry.FLEE_DISTANCE_INDEX] = 0f;
        predatorGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;

        FishPopulation fish = new FishPopulation(4);
        int prey = fish.spawn(150, 150, 20.0, new Genome(preyGenes));
        fish.spawn(150, 75, 200.0, new Genome(predatorGenes)); // threat 75 units in -y: beyond 60, within 90
        fish.setVelocity(prey, 0, -10); // facing -y, straight toward the threat

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < 10; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, t);
        }
        return Math.hypot(fish.x(0) - fish.x(1), fish.y(0) - fish.y(1));
    }
}
