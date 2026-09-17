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

/** SPEC.md §5.3 Behavior: "Territoriality — defends a home area," Milestone 19. */
class FishSystemTerritorialityTest {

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

    /** Two same-species fish, close enough to trigger both ordinary separation and territorial push. */
    private static FishPopulation twoCloseSameSpeciesFish(float territorialityA) {
        float[] genesA = GeneRegistry.STANDARD.defaults();
        genesA[GeneRegistry.TERRITORIALITY_INDEX] = territorialityA;
        genesA[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;

        float[] genesB = GeneRegistry.STANDARD.defaults();
        genesB[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;

        FishPopulation fish = new FishPopulation(4);
        int a = fish.spawn(150, 150, 20.0, new Genome(genesA));
        int b = fish.spawn(160, 150, 20.0, new Genome(genesB));
        fish.setSpeciesId(a, 0);
        fish.setSpeciesId(b, 0); // same species, so territoriality applies
        return fish;
    }

    @Test
    void highTerritorialityPushesApartFasterThanDefault() {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        fishConfig.minCarnivoryToHunt = 2.0; // no predation confound
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        double defaultGap = runAndGetFinalGap(fishConfig, geneticsConfig, algaeConfig, environment, 0f);
        double territorialGap = runAndGetFinalGap(fishConfig, geneticsConfig, algaeConfig, environment, 1f);

        assertTrue(territorialGap > defaultGap,
            "two same-species fish should end up farther apart when one has territoriality=1 than when it has the default 0: "
                + "default=" + defaultGap + " territorial=" + territorialGap);
    }

    private static double runAndGetFinalGap(FishConfig fishConfig, GeneticsConfig geneticsConfig, AlgaeConfig algaeConfig,
                                             Environment environment, float territorialityA) {
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        FishPopulation fish = twoCloseSameSpeciesFish(territorialityA);
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < 20; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, t);
        }
        return Math.abs(fish.x(0) - fish.x(1));
    }

    @Test
    void fightingATerritorialConflictCostsMoreEnergyThanNoConflict() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0;
        algaeConfig.growthRate = 0; // no food at all - isolates the territorial-fight tax from eating
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        fishConfig.minCarnivoryToHunt = 2.0;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        // Close same-species neighbor present: territoriality=1 should trigger the fight cost.
        FishPopulation withConflict = twoCloseSameSpeciesFish(1f);
        FishSystem systemWithConflict = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        AlgaeGrid algaeWithConflict = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        systemWithConflict.step(withConflict, algaeWithConflict, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 1);
        double energyWithConflict = withConflict.energy(0);

        // Lone fish, same territoriality, but nobody nearby to fight.
        float[] loneGenes = GeneRegistry.STANDARD.defaults();
        loneGenes[GeneRegistry.TERRITORIALITY_INDEX] = 1f;
        loneGenes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;
        FishPopulation lone = new FishPopulation(4);
        lone.spawn(150, 150, 20.0, new Genome(loneGenes));
        FishSystem systemLone = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        AlgaeGrid algaeLone = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        systemLone.step(lone, algaeLone, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 1);
        double energyLone = lone.energy(0);

        assertTrue(energyWithConflict < energyLone,
            "a territorial fish with a same-species neighbor nearby should lose more energy than an equally territorial fish alone: "
                + "withConflict=" + energyWithConflict + " lone=" + energyLone);
    }
}
