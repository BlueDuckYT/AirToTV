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

/** SPEC.md §4.6 Stage 1: "school (cohesion/alignment/separation)" — schoolingCohesion/schoolingAlignment genes, Milestone 11. */
class FishSystemSchoolingTest {

    private static final double WORLD_SIZE = 400.0;

    private static Environment neutralEnvironment() {
        EnvironmentConfig envConfig = new EnvironmentConfig();
        Biome biome = new Biome(envConfig.biomes.get(0));
        BiomeMap map = BiomeMap.uniform(biome, WORLD_SIZE, WORLD_SIZE);
        return new Environment(map, new BarrierSet(envConfig.barriers), envConfig);
    }

    private static FishConfig quietFishConfig() {
        FishConfig config = new FishConfig();
        config.maxAgeTicks = 1_000_000;
        config.wanderWeight = 0; // isolate schooling from wander noise
        config.wanderJitter = 0;
        config.seekFoodWeight = 0;
        config.separationWeight = 0; // isolate cohesion from the separation force that would otherwise fight it
        config.minCarnivoryToHunt = 2.0; // no predation confound
        return config;
    }

    /** A lone fish (schoolingCohesion=1) with a distant same-species group should drift measurably closer to it than a fish with schoolingCohesion=0. */
    @Test
    void highCohesionGenePullsAFishTowardASameSpeciesGroup() {
        double finalDistanceWithCohesion = runCohesionScenario(1f);
        double finalDistanceWithoutCohesion = runCohesionScenario(0f);

        assertTrue(finalDistanceWithCohesion < finalDistanceWithoutCohesion,
            "a fish with schoolingCohesion=1 should end up closer to the group than one with schoolingCohesion=0: "
                + "with=" + finalDistanceWithCohesion + " without=" + finalDistanceWithoutCohesion);
    }

    private static double runCohesionScenario(float cohesionGeneValue) {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.growthRate = 0;
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = quietFishConfig();
        fishConfig.schoolingRadius = 350; // must exceed the initial 300-unit gap, or the lone fish can't sense the group at all
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] loneGenes = GeneRegistry.STANDARD.defaults();
        loneGenes[GeneRegistry.SCHOOLING_COHESION_INDEX] = cohesionGeneValue;

        FishPopulation fish = new FishPopulation(16);
        int lone = fish.spawn(50, 200, 5.0, new Genome(loneGenes));
        fish.setSpeciesId(lone, 0);
        // A same-species group far away, all sharing the registry-default genome (cohesion=0, so
        // the group itself doesn't drift toward the lone fish and confound the measurement).
        // Species assigned directly rather than via SpeciesTracker.maybeRecluster: the lone
        // fish's schoolingCohesion=1 differs from the group's default 0 by the gene's full range,
        // which alone can clear the genetic-distance clustering threshold and put it in a
        // *different* species than the group — exactly the confound this test needs to avoid,
        // not something it's testing.
        for (int i = 0; i < 10; i++) {
            int j = fish.spawn(350, 200 + i, 5.0, Genome.defaults(GeneRegistry.STANDARD));
            fish.setSpeciesId(j, 0);
        }

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < 200; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, t);
        }

        return Math.abs(fish.x(0) - 350);
    }

    /** A fish with schoolingAlignment=1 near a same-species group all moving in one direction should end up heading closer to that direction than a fish with schoolingAlignment=0. */
    @Test
    void highAlignmentGeneMatchesTheGroupsHeading() {
        double headingErrorWithAlignment = runAlignmentScenario(1f);
        double headingErrorWithoutAlignment = runAlignmentScenario(0f);

        assertTrue(headingErrorWithAlignment < headingErrorWithoutAlignment,
            "a fish with schoolingAlignment=1 should end up heading closer to the group's direction: "
                + "with=" + headingErrorWithAlignment + " without=" + headingErrorWithoutAlignment);
    }

    private static double runAlignmentScenario(float alignmentGeneValue) {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.growthRate = 0;
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = quietFishConfig();
        fishConfig.schoolingRadius = 100;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] subjectGenes = GeneRegistry.STANDARD.defaults();
        subjectGenes[GeneRegistry.SCHOOLING_ALIGNMENT_INDEX] = alignmentGeneValue;

        FishPopulation fish = new FishPopulation(16);
        int subject = fish.spawn(200, 200, 5.0, new Genome(subjectGenes));
        fish.setVelocity(subject, 0, 10); // heading straight up (+Y)
        fish.setSpeciesId(subject, 0);

        // A same-species group already moving straight sideways (+X) — the subject, if aligning,
        // should be pulled away from its own +Y heading toward +X. Species assigned directly
        // rather than via SpeciesTracker — see the identical comment in runCohesionScenario for why.
        for (int i = 0; i < 10; i++) {
            int j = fish.spawn(150 + i * 5, 200, 5.0, Genome.defaults(GeneRegistry.STANDARD));
            fish.setVelocity(j, 10, 0);
            fish.setSpeciesId(j, 0);
        }

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < 30; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, t);
        }

        // Heading error against the group's (+X) direction: 0 = perfectly aligned, 1 = perfectly opposed.
        double vx = fish.vx(0);
        double vy = fish.vy(0);
        double speed = Math.hypot(vx, vy);
        if (speed < 1e-9) {
            return 1.0; // no movement at all counts as maximally unaligned
        }
        double dot = vx / speed; // dot product with unit vector (1, 0)
        return 1.0 - dot;
    }
}
