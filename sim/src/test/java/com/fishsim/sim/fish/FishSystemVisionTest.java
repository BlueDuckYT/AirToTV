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

/** SPEC.md §5.3 Senses: "Vision range — detect things farther away," Milestone 13. */
class FishSystemVisionTest {

    private static final double WORLD_SIZE = 300.0;

    private static Environment neutralEnvironment() {
        EnvironmentConfig envConfig = new EnvironmentConfig();
        Biome biome = new Biome(envConfig.biomes.get(0));
        BiomeMap map = BiomeMap.uniform(biome, WORLD_SIZE, WORLD_SIZE);
        return new Environment(map, new BarrierSet(envConfig.barriers), envConfig);
    }

    private static FishConfig noConfoundsFishConfig() {
        FishConfig config = new FishConfig();
        config.wanderWeight = 0;
        config.movementCostCoefficient = 0;
        config.minCarnivoryToHunt = 2.0; // no predation confound
        config.senseRadius = 40.0; // cellRadius=2 at the default gene value (cellSize=20)
        return config;
    }

    @Test
    void higherVisionRangeDetectsFoodFartherAway() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0;
        algaeConfig.growthRate = 0;
        algaeConfig.spreadRate = 0;
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        // 3 cells away from the fish's starting cell — beyond the default gene's 2-cell reach,
        // within the high-vision gene's 4-cell reach (senseRadius=40, cellSize=20).
        algae.add(algae.cellX(170), algae.cellY(150), algaeConfig.maxEnergyPerCell, algaeConfig.maxEnergyPerCell);

        Environment environment = neutralEnvironment();
        FishConfig fishConfig = noConfoundsFishConfig();
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] defaultGenes = GeneRegistry.STANDARD.defaults(); // visionRange = 1.0
        float[] highVisionGenes = GeneRegistry.STANDARD.defaults();
        highVisionGenes[GeneRegistry.VISION_RANGE_INDEX] = 2.0f;

        double defaultFishFinalX = runAndGetFinalX(fishConfig, geneticsConfig, algaeConfig, environment, defaultGenes);
        double highVisionFishFinalX = runAndGetFinalX(fishConfig, geneticsConfig, algaeConfig, environment, highVisionGenes);

        assertTrue(Math.abs(defaultFishFinalX - 100.0) < 1.0,
            "a default-vision fish shouldn't detect food 3 cells away and so shouldn't move: finalX=" + defaultFishFinalX);
        assertTrue(highVisionFishFinalX > 105.0,
            "a high-vision fish should detect the distant food and swim toward it: finalX=" + highVisionFishFinalX);
    }

    private static double runAndGetFinalX(FishConfig fishConfig, GeneticsConfig geneticsConfig, AlgaeConfig algaeConfig,
                                           Environment environment, float[] genes) {
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        algae.add(algae.cellX(170), algae.cellY(150), algaeConfig.maxEnergyPerCell, algaeConfig.maxEnergyPerCell);
        FishPopulation fish = new FishPopulation(4);
        // Energy kept below reproductionEnergyThreshold's default (15) so this single fish never
        // reproduces mid-run — an offspring scattered nearby would push the parent via the
        // separation force, a movement confound unrelated to vision range.
        fish.spawn(100, 150, 10.0, new Genome(genes));
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < 20; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, t);
        }
        return fish.x(0);
    }

    @Test
    void aboveDefaultVisionRangeCostsMoreEnergyThanTheDefault() {
        double energyAtDefault = runOneTick(1.0f);
        double energyAboveDefault = runOneTick(2.5f);

        assertTrue(energyAboveDefault < energyAtDefault,
            "a fish with visionRange=2.5 should lose more energy per tick than one at the neutral default of 1.0: "
                + "default=" + energyAtDefault + " above=" + energyAboveDefault);
    }

    @Test
    void belowDefaultVisionRangeCostsNothingExtra() {
        double energyAtDefault = runOneTick(1.0f);
        double energyBelowDefault = runOneTick(0.4f);

        assertEquals(energyAtDefault, energyBelowDefault, 1e-9,
            "only the portion of visionRange ABOVE the neutral default should be taxed — below it should cost the same as at it");
    }

    private static double runOneTick(float visionRangeValue) {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0;
        algaeConfig.growthRate = 0; // no food at all - isolates the vision-range tax from eating
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = noConfoundsFishConfig();
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        float[] genes = GeneRegistry.STANDARD.defaults();
        genes[GeneRegistry.VISION_RANGE_INDEX] = visionRangeValue;
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 150, 20.0, new Genome(genes));
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 1);
        return fish.energy(0);
    }
}
