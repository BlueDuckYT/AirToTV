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

/** SPEC.md §4.7: sexual reproduction, mate choice, compatibility. */
class FishSystemReproductionTest {

    private static final double WORLD_SIZE = 200.0;

    private static Environment neutralEnvironment() {
        EnvironmentConfig envConfig = new EnvironmentConfig();
        Biome biome = new Biome(envConfig.biomes.get(0));
        BiomeMap map = BiomeMap.uniform(biome, WORLD_SIZE, WORLD_SIZE);
        return new Environment(map, new BarrierSet(envConfig.barriers), envConfig);
    }

    /** Abundant food + cheap movement, so fish reliably reach the reproduction threshold quickly. */
    private static FishConfig richFishConfig() {
        FishConfig config = new FishConfig();
        config.maxAgeTicks = 1_000_000;
        config.startingEnergy = 20.0;
        config.eatRate = 10.0;
        config.digestionEfficiency = 0.9;
        config.movementCostCoefficient = 0.0001;
        config.wanderWeight = 0; // keep the two fish from drifting apart
        // dietPosition's registry default (0.15) clears the registry default
        // minCarnivoryToHunt (0.1), so without this every test below would double as an
        // unintended predation experiment (Milestone 6) - these tests are about reproduction.
        config.minCarnivoryToHunt = 2.0;
        return config;
    }

    private static AlgaeConfig richAlgaeConfig() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.growthRate = 5.0;
        algaeConfig.spreadRate = 0;
        algaeConfig.maxEnergyPerCell = 100.0;
        algaeConfig.initialFillFraction = 1.0;
        return algaeConfig;
    }

    private static Genome genomeWith(int geneIndex, float value) {
        float[] values = GeneRegistry.STANDARD.defaults();
        values[geneIndex] = value;
        return new Genome(values);
    }

    @Test
    void compatibleWillingFishProduceSexualOffspringWithBothParentsRecorded() {
        AlgaeConfig algaeConfig = richAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = richFishConfig();
        GeneticsConfig geneticsConfig = new GeneticsConfig();
        geneticsConfig.mutationRate = 0; // isolate crossover from mutation for this check

        float[] genesA = GeneRegistry.STANDARD.defaults();
        genesA[GeneRegistry.SEXUAL_REPRODUCTION_TENDENCY_INDEX] = 1f; // always attempt sexual
        genesA[GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX] = 15f;
        // Distinct from B (so a blended child is checkable) but not so distinct that genetic
        // distance (now over 18 genes, Milestone 7) clears matingCompatibilityDistanceThreshold.
        genesA[GeneRegistry.BODY_LENGTH_INDEX] = 0.8f;

        float[] genesB = GeneRegistry.STANDARD.defaults();
        // Also forced sexual: with the registry default (0.5) B could independently reproduce
        // asexually on its own schedule, appending an unrelated single-parent offspring that
        // could beat A+B's sexual offspring to index 2 and break this test's assumption below.
        genesB[GeneRegistry.SEXUAL_REPRODUCTION_TENDENCY_INDEX] = 1f;
        genesB[GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX] = 15f;
        genesB[GeneRegistry.BODY_LENGTH_INDEX] = 1.6f;

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 20.0, new Genome(genesA));
        fish.spawn(101, 100, 20.0, new Genome(genesB));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);

        int tick = 0;
        while (fish.count() < 3 && tick < 200) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, 1);
            tick++;
        }

        assertTrue(fish.count() >= 3, "expected at least one offspring within 200 ticks");
        int child = 2;
        assertTrue(fish.parentAId(child) == fish.fishId(0) || fish.parentAId(child) == fish.fishId(1),
            "child's parentA should be one of the two original fish");
        assertTrue(fish.parentBId(child) != FishPopulation.NO_PARENT,
            "sexual offspring should have both parents recorded");
        float childBodyLength = fish.genome(child).get(GeneRegistry.BODY_LENGTH_INDEX);
        assertTrue(childBodyLength >= 0.8f && childBodyLength <= 1.6f,
            "with mutation disabled, blended bodyLength should fall between the two parents: " + childBodyLength);
    }

    @Test
    void asexualOffspringHasOnlyOneParentRecorded() {
        AlgaeConfig algaeConfig = richAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = richFishConfig();
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 20.0, genomeWith(GeneRegistry.SEXUAL_REPRODUCTION_TENDENCY_INDEX, 0f));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);

        int tick = 0;
        while (fish.count() < 2 && tick < 200) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, 1);
            tick++;
        }

        assertTrue(fish.count() >= 2, "expected asexual reproduction within 200 ticks");
        assertEquals(fish.fishId(0), fish.parentAId(1));
        assertEquals(FishPopulation.NO_PARENT, fish.parentBId(1));
        assertEquals(fish.generation(0) + 1, fish.generation(1));
        assertTrue(fish.childrenCount(0) >= 1,
            "parent's cumulative childrenCount (SPEC.md §7.3 inspector) should reflect the birth");
    }

    @Test
    void geneticallyIncompatibleFishDoNotInterbreed() {
        AlgaeConfig algaeConfig = richAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = richFishConfig();
        GeneticsConfig geneticsConfig = new GeneticsConfig();
        geneticsConfig.mutationRate = 0; // no drift; incompatibility must hold for the whole run

        float[] genesA = GeneRegistry.STANDARD.defaults();
        genesA[GeneRegistry.SEXUAL_REPRODUCTION_TENDENCY_INDEX] = 1f; // always attempt sexual, never falls back
        genesA[GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX] = 15f;

        // Diverge on many genes so the genetic distance clears matingCompatibilityDistanceThreshold.
        // Also forced sexual (not the registry default 0.5) so B can't independently reproduce
        // asexually and grow the population on its own, which would confound this assertion.
        float[] genesB = GeneRegistry.STANDARD.defaults();
        genesB[GeneRegistry.SEXUAL_REPRODUCTION_TENDENCY_INDEX] = 1f;
        genesB[GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX] = 15f;
        genesB[GeneRegistry.BODY_LENGTH_INDEX] = 2.5f;
        // Deliberately not maxing out metabolismRate here (that also triples the speed cap via
        // speedMultiplier, Milestone 4) - combined with the default separation force pushing two
        // fish spawned 1 unit apart away from each other, that was enough high-speed movement
        // cost to starve fish B before 300 ticks were up, an unrelated confound. The other six
        // divergent genes already put genetic distance well past the compatibility threshold.
        genesB[GeneRegistry.OPTIMAL_TEMPERATURE_INDEX] = 30f;
        genesB[GeneRegistry.TEMPERATURE_TOLERANCE_INDEX] = 15f;
        genesB[GeneRegistry.CLUTCH_SIZE_INDEX] = 6f;
        genesB[GeneRegistry.EGG_ENERGY_INDEX] = 10f;
        genesB[GeneRegistry.BODY_HUE_INDEX] = 0f;

        FishPopulation fish = new FishPopulation(4);
        // Spawned beyond separationRadius (15, default) but within mateSearchRadius (40,
        // default): far enough apart that the default separation force (very strong at 1 unit -
        // it's what starved B, the heavier of the two, before this fix) doesn't fire, while
        // still close enough for findMate() to actually consider them as candidates.
        fish.spawn(100, 100, 20.0, new Genome(genesA));
        fish.spawn(120, 100, 20.0, new Genome(genesB));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);

        for (int t = 0; t < 300; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, 1);
        }

        assertEquals(2, fish.count(),
            "genetically incompatible fish forced into sexual-only mode should never produce offspring");
    }

    @Test
    void pickyFishRejectsAMateOutsideItsHuePreference() {
        AlgaeConfig algaeConfig = richAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = richFishConfig();
        GeneticsConfig geneticsConfig = new GeneticsConfig();
        geneticsConfig.mutationRate = 0;

        float[] pickyGenes = GeneRegistry.STANDARD.defaults();
        pickyGenes[GeneRegistry.SEXUAL_REPRODUCTION_TENDENCY_INDEX] = 1f;
        pickyGenes[GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX] = 15f;
        pickyGenes[GeneRegistry.MATE_PREFERENCE_HUE_INDEX] = 0.0f;
        pickyGenes[GeneRegistry.MATE_PREFERENCE_STRENGTH_INDEX] = 1f; // maximally picky

        // Also forced sexual (so it can't independently reproduce asexually) and also maximally
        // picky with the same 0.0 preference (so it rejects the picky fish's default bodyHue,
        // 0.55, right back) — mate preference is evaluated one-sidedly per initiator (SPEC.md
        // §4.7 describes the chooser's preference, not mutual consent), so without this the
        // mismatched fish could independently "choose" the picky fish using its own lenient
        // default preference and produce an unrelated offspring that confounds this assertion.
        float[] mismatchedGenes = GeneRegistry.STANDARD.defaults();
        mismatchedGenes[GeneRegistry.SEXUAL_REPRODUCTION_TENDENCY_INDEX] = 1f;
        mismatchedGenes[GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX] = 15f;
        mismatchedGenes[GeneRegistry.MATE_PREFERENCE_HUE_INDEX] = 0.0f;
        mismatchedGenes[GeneRegistry.MATE_PREFERENCE_STRENGTH_INDEX] = 1f;
        mismatchedGenes[GeneRegistry.BODY_HUE_INDEX] = 0.5f; // as far from 0.0 as a hue can be

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 20.0, new Genome(pickyGenes));
        fish.spawn(101, 100, 20.0, new Genome(mismatchedGenes));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);

        for (int t = 0; t < 300; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, 1);
        }

        assertEquals(2, fish.count(), "a maximally picky fish should reject a maximally mismatched-hue mate");
    }
}
