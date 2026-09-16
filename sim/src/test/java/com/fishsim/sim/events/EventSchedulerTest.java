package com.fishsim.sim.events;

import com.fishsim.sim.config.AlgaeConfig;
import com.fishsim.sim.config.EnvironmentConfig;
import com.fishsim.sim.config.EventsConfig;
import com.fishsim.sim.config.ScriptedEventSpec;
import com.fishsim.sim.ecology.AlgaeGrid;
import com.fishsim.sim.environment.BarrierSet;
import com.fishsim.sim.environment.Biome;
import com.fishsim.sim.environment.BiomeMap;
import com.fishsim.sim.environment.Environment;
import com.fishsim.sim.fish.FishPopulation;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.Genome;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SPEC.md §4.9: environmental events — seasons, climate shift, scripted food booms/crashes/disasters. */
class EventSchedulerTest {

    private static final double WORLD_SIZE = 200.0;

    private static Environment neutralEnvironment() {
        EnvironmentConfig envConfig = new EnvironmentConfig();
        Biome biome = new Biome(envConfig.biomes.get(0));
        BiomeMap map = BiomeMap.uniform(biome, WORLD_SIZE, WORLD_SIZE);
        return new Environment(map, new BarrierSet(envConfig.barriers), envConfig);
    }

    @Test
    void disabledEventsLeaveEnvironmentCompletelyNeutral() {
        EventScheduler scheduler = new EventScheduler();
        Environment environment = neutralEnvironment();
        FishPopulation fish = new FishPopulation(4);
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, new AlgaeConfig());
        double baseTemperature = environment.temperatureAt(50, 50);
        double baseGrowth = environment.algaeGrowthMultiplierAt(50, 50);

        scheduler.apply(1, new EventsConfig(), environment, fish, algae);

        assertEquals(baseTemperature, environment.temperatureAt(50, 50), 1e-9);
        assertEquals(baseGrowth, environment.algaeGrowthMultiplierAt(50, 50), 1e-9);
    }

    @Test
    void seasonsCycleTemperatureSinusoidally() {
        EventScheduler scheduler = new EventScheduler();
        Environment environment = neutralEnvironment();
        FishPopulation fish = new FishPopulation(4);
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, new AlgaeConfig());
        EventsConfig config = new EventsConfig();
        config.seasonsEnabled = true;
        config.seasonPeriodTicks = 100;
        config.seasonTemperatureAmplitude = 10.0;

        double baseTemperature = environment.temperatureAt(50, 50);

        scheduler.apply(25, config, environment, fish, algae); // quarter period -> sin(pi/2) = 1 (peak)
        double peak = environment.temperatureAt(50, 50);
        scheduler.apply(75, config, environment, fish, algae); // three-quarter period -> sin(3pi/2) = -1 (trough)
        double trough = environment.temperatureAt(50, 50);

        assertEquals(baseTemperature + 10.0, peak, 1e-6);
        assertEquals(baseTemperature - 10.0, trough, 1e-6);
    }

    @Test
    void climateShiftAccumulatesMonotonically() {
        EventScheduler scheduler = new EventScheduler();
        Environment environment = neutralEnvironment();
        FishPopulation fish = new FishPopulation(4);
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, new AlgaeConfig());
        EventsConfig config = new EventsConfig();
        config.climateShiftPerTick = 0.01;

        double baseTemperature = environment.temperatureAt(50, 50);
        for (long t = 1; t <= 100; t++) {
            scheduler.apply(t, config, environment, fish, algae);
        }

        assertEquals(baseTemperature + 1.0, environment.temperatureAt(50, 50), 1e-6,
            "100 ticks at 0.01/tick should have shifted temperature by exactly 1.0 degree");
        assertEquals(1.0, scheduler.climateShiftAccumulated(), 1e-9);
    }

    @Test
    void foodBoomRaisesGrowthOnlyForItsDuration() {
        EventScheduler scheduler = new EventScheduler();
        Environment environment = neutralEnvironment();
        FishPopulation fish = new FishPopulation(4);
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, new AlgaeConfig());
        EventsConfig config = new EventsConfig();
        ScriptedEventSpec boom = new ScriptedEventSpec();
        boom.id = "boom";
        boom.type = ScriptedEventSpec.Type.FOOD_BOOM;
        boom.triggerTick = 50;
        boom.durationTicks = 20;
        boom.growthMultiplier = 3.0;
        config.scriptedEvents.add(boom);

        // apply() must see every exact tick (like World.step()'s real tick-by-tick loop does) -
        // the start/end event logging checks for exact equality against triggerTick/end-tick, so
        // skipping straight to an arbitrary later tick (as an earlier version of this test did)
        // would silently skip those boundary ticks and miss the logged events entirely.
        for (long t = 1; t <= 10; t++) {
            scheduler.apply(t, config, environment, fish, algae);
        }
        assertEquals(1.0, environment.algaeGrowthMultiplierAt(50, 50), 1e-9, "before the boom, growth should be unchanged");

        for (long t = 11; t <= 55; t++) {
            scheduler.apply(t, config, environment, fish, algae);
        }
        assertEquals(3.0, environment.algaeGrowthMultiplierAt(50, 50), 1e-9, "during the boom, growth should be multiplied");

        for (long t = 56; t <= 71; t++) {
            scheduler.apply(t, config, environment, fish, algae);
        }
        assertEquals(1.0, environment.algaeGrowthMultiplierAt(50, 50), 1e-9, "after the boom ends, growth should return to normal");

        boolean sawStart = false;
        boolean sawEnd = false;
        for (EnvironmentalEvent event : scheduler.events()) {
            if (event.message.contains("began")) {
                sawStart = true;
            }
            if (event.message.contains("ended")) {
                sawEnd = true;
            }
        }
        assertTrue(sawStart && sawEnd, "boom start/end should both be logged");
    }

    @Test
    void disasterKillsOnlyFishInsideItsRegionAndClearsAlgaeThere() {
        EventScheduler scheduler = new EventScheduler();
        Environment environment = neutralEnvironment();
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 1.0;
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);

        FishPopulation fish = new FishPopulation(4);
        Genome genome = Genome.defaults(GeneRegistry.STANDARD);
        int insideFish = fish.spawn(20, 20, 10, genome); // inside the disaster region below
        int outsideFish = fish.spawn(150, 150, 10, genome); // outside it

        EventsConfig config = new EventsConfig();
        ScriptedEventSpec disaster = new ScriptedEventSpec();
        disaster.id = "quake";
        disaster.type = ScriptedEventSpec.Type.DISASTER;
        disaster.triggerTick = 10;
        disaster.minX = 0;
        disaster.minY = 0;
        disaster.maxX = 50;
        disaster.maxY = 50;
        config.scriptedEvents.add(disaster);

        scheduler.apply(10, config, environment, fish, algae);

        assertEquals(1, fish.count(), "only the fish inside the disaster region should have been killed");
        assertEquals(150, fish.x(0), 1e-9, "the surviving fish should be the one that was outside the region");
        assertEquals(0.0, algae.energyAt(algae.cellX(20), algae.cellY(20)), 1e-9, "algae inside the region should be cleared");
        assertTrue(algae.energyAt(algae.cellX(150), algae.cellY(150)) > 0, "algae outside the region should be untouched");

        boolean loggedDisaster = false;
        for (EnvironmentalEvent event : scheduler.events()) {
            if (event.message.contains("Disaster") && event.message.contains("quake")) {
                loggedDisaster = true;
            }
        }
        assertTrue(loggedDisaster, "the disaster should be logged as a notable event (SPEC.md §6)");
    }
}
