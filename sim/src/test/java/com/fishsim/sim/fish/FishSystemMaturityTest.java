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

/** SPEC.md §5.3 Reproduction: "Maturity age / size — when reproduction starts," Milestone 12. */
class FishSystemMaturityTest {

    private static final double WORLD_SIZE = 200.0;

    private static Environment neutralEnvironment() {
        EnvironmentConfig envConfig = new EnvironmentConfig();
        Biome biome = new Biome(envConfig.biomes.get(0));
        BiomeMap map = BiomeMap.uniform(biome, WORLD_SIZE, WORLD_SIZE);
        return new Environment(map, new BarrierSet(envConfig.barriers), envConfig);
    }

    /** Abundant food + cheap movement, so energy is never the limiting factor — isolates the age gate. */
    private static FishConfig richFishConfig() {
        FishConfig config = new FishConfig();
        config.startingEnergy = 20.0;
        config.eatRate = 10.0;
        config.digestionEfficiency = 0.9;
        config.movementCostCoefficient = 0.0001;
        config.wanderWeight = 0;
        config.minCarnivoryToHunt = 2.0; // no predation confound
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

    @Test
    void immatureFishNeverReproducesEvenWithAbundantEnergy() {
        AlgaeConfig algaeConfig = richAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = richFishConfig();
        fishConfig.maxAgeTicks = 1000; // dies of old age before ever maturing
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] genes = GeneRegistry.STANDARD.defaults();
        genes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f; // far beyond this run's lifespan
        genes[GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX] = 5f; // trivially satisfied

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 20.0, new Genome(genes));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < 999; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, t);
        }

        assertEquals(1, fish.count(), "an immature fish (maturityAge far beyond its lifespan) should never reproduce");
    }

    @Test
    void fishReproducesOnceItReachesMaturityAge() {
        AlgaeConfig algaeConfig = richAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = richFishConfig();
        fishConfig.maxAgeTicks = 1_000_000;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] genes = GeneRegistry.STANDARD.defaults();
        genes[GeneRegistry.MATURITY_AGE_INDEX] = 100f;
        genes[GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX] = 5f;
        genes[GeneRegistry.SEXUAL_REPRODUCTION_TENDENCY_INDEX] = 0f; // asexual only, simpler to reason about

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 20.0, new Genome(genes));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);

        int tick = 0;
        while (fish.count() < 2 && tick < 150) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, tick);
            tick++;
        }

        assertTrue(fish.count() >= 2, "the fish should reproduce shortly after reaching maturityAge=100, well within 150 ticks");
        assertTrue(tick >= 100, "reproduction should not have happened before maturityAge was reached: first birth at tick " + tick);
    }

    @Test
    void lowMaturityAgeCostsMoreEnergyPerTickThanHighMaturityAge() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0;
        algaeConfig.growthRate = 0; // no food at all - isolates the maturity-age tax from eating
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        fishConfig.minCarnivoryToHunt = 2.0;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        double energyAfterLowMaturity = runOneTick(fishConfig, geneticsConfig, algaeConfig, environment, 0f);
        double energyAfterHighMaturity = runOneTick(fishConfig, geneticsConfig, algaeConfig, environment, 3000f);

        assertTrue(energyAfterLowMaturity < energyAfterHighMaturity,
            "a fish with maturityAge=0 (rushed development) should lose more energy per tick than one with maturityAge=3000: "
                + "low=" + energyAfterLowMaturity + " high=" + energyAfterHighMaturity);
    }

    private static double runOneTick(FishConfig fishConfig, GeneticsConfig geneticsConfig, AlgaeConfig algaeConfig,
                                      Environment environment, float maturityAgeValue) {
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        float[] genes = GeneRegistry.STANDARD.defaults();
        genes[GeneRegistry.MATURITY_AGE_INDEX] = maturityAgeValue;
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 20.0, new Genome(genes));
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 1);
        return fish.energy(0);
    }
}
