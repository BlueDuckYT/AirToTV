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

/** SPEC.md §5.3 Diet: "Prey size preference — target small vs large prey," Milestone 17. */
class FishSystemPreySizePreferenceTest {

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
     * A predator with mouthSize/bodyLength sized so maxPreyMass = 4.0, facing one small prey
     * (mass ~0.4, relative size ~0.1) and one large prey (mass ~2.0, relative size ~0.5), both
     * otherwise identical (matching body hue and the predator's color preference exactly, so hue
     * plays no differentiating role) and equidistant. The predator's own preySizePreference gene
     * decides which one it notices and attacks.
     */
    @Test
    void aPredatorPreferringSmallPreyReliablyCatchesTheSmallOneOverTheLargeOne() {
        assertEatsPreferred(0f, "small");
    }

    @Test
    void aPredatorPreferringLargePreyReliablyCatchesTheLargeOneOverTheSmallOne() {
        assertEatsPreferred(0.5f, "large");
    }

    private static void assertEatsPreferred(float sizePreference, String expectedVictim) {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        // High enough that even the less-preferred candidate is still very likely detected this
        // tick (avoiding RNG-draw flakiness), while staying low enough that detection doesn't
        // clamp to 1.0 for both and erase the preference-driven ranking being tested.
        fishConfig.baseDetectionChance = 0.65;
        fishConfig.contrastDetectionWeight = 0;
        fishConfig.preferenceDetectionWeight = 0;
        fishConfig.baseCatchChance = 1.0; // whichever prey is detected is always caught
        fishConfig.minCarnivoryToHunt = 0.1;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] predatorGenes = GeneRegistry.STANDARD.defaults();
        predatorGenes[GeneRegistry.DIET_POSITION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 2f;
        predatorGenes[GeneRegistry.BODY_LENGTH_INDEX] = 2f; // mass=2.0, maxPreyMass = 2*2.0 = 4.0
        predatorGenes[GeneRegistry.AGGRESSION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;
        predatorGenes[GeneRegistry.PREY_SIZE_PREFERENCE_INDEX] = sizePreference;

        float[] smallPreyGenes = GeneRegistry.STANDARD.defaults();
        smallPreyGenes[GeneRegistry.BODY_LENGTH_INDEX] = 0.4f; // relative size 0.4/4.0 = 0.1
        smallPreyGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;
        smallPreyGenes[GeneRegistry.ARMOR_INDEX] = 0f;
        smallPreyGenes[GeneRegistry.SPINES_INDEX] = 0f;
        smallPreyGenes[GeneRegistry.TOXICITY_INDEX] = 0f;

        float[] largePreyGenes = GeneRegistry.STANDARD.defaults();
        largePreyGenes[GeneRegistry.BODY_LENGTH_INDEX] = 2f; // relative size 2.0/4.0 = 0.5
        largePreyGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;
        largePreyGenes[GeneRegistry.ARMOR_INDEX] = 0f;
        largePreyGenes[GeneRegistry.SPINES_INDEX] = 0f;
        largePreyGenes[GeneRegistry.TOXICITY_INDEX] = 0f;

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 50.0, new Genome(predatorGenes));
        fish.spawn(105, 100, 20.0, new Genome(smallPreyGenes));
        fish.spawn(95, 100, 20.0, new Genome(largePreyGenes));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 0);

        assertEquals(2, fish.count(), "exactly one of the two prey should have been eaten");

        // Predator stays at index 0 (never removed); the surviving prey is whichever of the two
        // wasn't swap-removed, found by its distinctive mass.
        double survivorMass = fish.mass(1);
        boolean preferredSmall = "small".equals(expectedVictim);
        if (preferredSmall) {
            assertEquals(2.0, survivorMass, 0.01, "the large prey should be the survivor when the predator prefers small prey");
        } else {
            assertEquals(0.4, survivorMass, 0.01, "the small prey should be the survivor when the predator prefers large prey");
        }
    }
}
