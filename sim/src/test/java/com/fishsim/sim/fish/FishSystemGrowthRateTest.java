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

/** SPEC.md §5.3 Physiology: "Growth rate — reach adult size faster," Milestone 26. */
class FishSystemGrowthRateTest {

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

    @Test
    void growthMechanicIsANoOpWhenGrowthDurationTicksIsZero() {
        // The default: growthDurationTicks = 0. Even an extreme growthRate value should cost
        // nothing, confirming the mechanic is a structural no-op rather than merely untested.
        double energySlow = runOneTick(new FishConfig(), 0.5f);
        double energyFast = runOneTick(new FishConfig(), 2.0f);

        assertEquals(energySlow, energyFast, 1e-9,
            "with growthDurationTicks at its default of 0, growthRate should have no effect on energy at all: "
                + "slow=" + energySlow + " fast=" + energyFast);
    }

    @Test
    void higherGrowthRateFinishesTheYouthTaxSoonerThanLower() {
        FishConfig fishConfig = new FishConfig();
        fishConfig.growthDurationTicks = 90; // 3 sim-seconds at 30 ticks/sec
        fishConfig.growthCostCoefficient = 1.0;

        // At age 45 (half of growthDurationTicks): growthRate=2 finishes its (90/2=45-tick) growth
        // period exactly here (progress=1, cost=0); growthRate=0.5 is only a third of the way
        // through its (90/0.5=180-tick) period (progress=0.25, cost>0).
        double energySlowAtHalfway = runManyTicksAndGetEnergy(fishConfig, 0.5f, 45);
        double energyFastAtHalfway = runManyTicksAndGetEnergy(fishConfig, 2.0f, 45);

        assertTrue(energyFastAtHalfway > energySlowAtHalfway,
            "a fish with growthRate=2.0 should have paid less cumulative youth tax by age 45 than one with growthRate=0.5: "
                + "slow=" + energySlowAtHalfway + " fast=" + energyFastAtHalfway);
    }

    private static double runOneTick(FishConfig fishConfig, float growthRateValue) {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        Environment environment = neutralEnvironment();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        fishConfig.minCarnivoryToHunt = 2.0;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        float[] genes = GeneRegistry.STANDARD.defaults();
        genes[GeneRegistry.GROWTH_RATE_INDEX] = growthRateValue;
        genes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 20.0, new Genome(genes));
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 1);
        return fish.energy(0);
    }

    private static double runManyTicksAndGetEnergy(FishConfig fishConfig, float growthRateValue, int ticks) {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        Environment environment = neutralEnvironment();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        fishConfig.minCarnivoryToHunt = 2.0;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        float[] genes = GeneRegistry.STANDARD.defaults();
        genes[GeneRegistry.GROWTH_RATE_INDEX] = growthRateValue;
        genes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 1000.0, new Genome(genes)); // abundant energy, so it never dies mid-run
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < ticks; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, t);
        }
        return fish.energy(0);
    }
}
