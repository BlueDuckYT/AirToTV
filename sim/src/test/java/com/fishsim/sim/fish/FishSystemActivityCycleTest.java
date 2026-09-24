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
import com.fishsim.sim.events.EventScheduler;
import com.fishsim.sim.config.EventsConfig;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.Genome;
import com.fishsim.sim.rng.Rng;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** SPEC.md §5.3 Behavior: "Activity cycle — diurnal vs nocturnal," Milestone 21. */
class FishSystemActivityCycleTest {

    private static final double WORLD_SIZE = 200.0;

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
        return config;
    }

    @Test
    void defaultActivityCycleCostsNothingAtTheSurfaceWithNoDayNightCycle() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0;
        algaeConfig.growthRate = 0; // no food - isolates the activity-cycle tax
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = noConfoundsFishConfig();
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        double defaultCycleEnergy = runOneTick(fishConfig, geneticsConfig, algaeConfig, environment, 1.0f, 0);
        double mismatchedCycleEnergy = runOneTick(fishConfig, geneticsConfig, algaeConfig, environment, 0.0f, 0);

        assertTrue(mismatchedCycleEnergy < defaultCycleEnergy,
            "a fish with activityCycle=0 (nocturnal) at the sunny surface should lose more energy than one at the default 1.0 (diurnal): "
                + "default=" + defaultCycleEnergy + " mismatched=" + mismatchedCycleEnergy);
    }

    @Test
    void activityCycleCostGrowsWithDepthEvenAtTheDefault() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0;
        algaeConfig.growthRate = 0;
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = noConfoundsFishConfig();
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] genes = GeneRegistry.STANDARD.defaults(); // activityCycle = 1.0
        genes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;

        AlgaeGrid algaeShallow = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        FishPopulation shallowFish = new FishPopulation(4);
        shallowFish.spawn(100, 0, 20.0, new Genome(genes));
        FishSystem shallowSystem = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        shallowSystem.step(shallowFish, algaeShallow, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 1);

        AlgaeGrid algaeDeep = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        FishPopulation deepFish = new FishPopulation(4);
        deepFish.spawn(100, 200, 20.0, new Genome(genes));
        FishSystem deepSystem = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        deepSystem.step(deepFish, algaeDeep, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 1);

        assertTrue(deepFish.energy(0) < shallowFish.energy(0),
            "even at the default activityCycle=1.0, a deeper fish (dimmer light) should lose more energy to the mismatch tax than a "
                + "surface fish: shallow=" + shallowFish.energy(0) + " deep=" + deepFish.energy(0));
    }

    private static double runOneTick(FishConfig fishConfig, GeneticsConfig geneticsConfig, AlgaeConfig algaeConfig,
                                      Environment environment, float activityCycleValue, double y) {
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        float[] genes = GeneRegistry.STANDARD.defaults();
        genes[GeneRegistry.ACTIVITY_CYCLE_INDEX] = activityCycleValue;
        genes[GeneRegistry.MATURITY_AGE_INDEX] = 5000f;
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, y, 20.0, new Genome(genes));
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 1);
        return fish.energy(0);
    }

    @Test
    void dayNightCycleActuallyVariesLightOverTime() {
        EnvironmentConfig envConfig = new EnvironmentConfig();
        Biome biome = new Biome(envConfig.biomes.get(0));
        BiomeMap map = BiomeMap.uniform(biome, WORLD_SIZE, WORLD_SIZE);
        Environment environment = new Environment(map, new BarrierSet(envConfig.barriers), envConfig);

        EventsConfig eventsConfig = new EventsConfig();
        eventsConfig.dayNightEnabled = true;
        eventsConfig.dayNightPeriodTicks = 100;
        eventsConfig.dayNightLightAmplitude = 0.5;

        EventScheduler scheduler = new EventScheduler();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, new AlgaeConfig());
        FishPopulation fish = new FishPopulation(4);

        scheduler.apply(0, eventsConfig, environment, fish, algae);
        double lightAtNoonish = environment.lightAt(100, 0);
        scheduler.apply(75, eventsConfig, environment, fish, algae); // quarter-cycle later: trough
        double lightAtTrough = environment.lightAt(100, 0);

        assertTrue(Math.abs(lightAtNoonish - lightAtTrough) > 0.1,
            "light should meaningfully differ between two points a quarter of a day/night cycle apart: "
                + "t0=" + lightAtNoonish + " t75=" + lightAtTrough);
    }
}
