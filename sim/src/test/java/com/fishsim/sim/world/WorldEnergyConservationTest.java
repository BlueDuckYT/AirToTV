package com.fishsim.sim.world;

import com.fishsim.sim.config.SimConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SPEC.md §11: "no energy is created from nothing in a closed test scenario." With algae growth
 * and diffusion turned off, energy only ever leaves the system (metabolism, movement cost, and
 * digestion inefficiency all destroy it; nothing here creates it), so total system energy must
 * be non-increasing tick over tick.
 */
class WorldEnergyConservationTest {

    @Test
    void closedSystemEnergyNeverIncreases() {
        SimConfig config = new SimConfig();
        config.algae.growthRate = 0;
        config.algae.spreadRate = 0;
        config.fish.initialCount = 50;
        World world = new World(config, 7L);

        double previous = world.totalSystemEnergy();
        for (int t = 0; t < 500; t++) {
            world.step();
            double current = world.totalSystemEnergy();
            assertTrue(current <= previous + 1e-9,
                "energy increased at tick " + (t + 1) + ": " + previous + " -> " + current);
            previous = current;
        }
    }

    @Test
    void openSystemGrowthDoesAddEnergy() {
        // Sanity check for the other direction: with growth enabled, energy input from the
        // environment (SPEC.md §4.1 "light/nutrients") is expected and not a bug.
        SimConfig config = new SimConfig();
        config.fish.initialCount = 0; // isolate algae growth from any consumption
        World world = new World(config, 7L);

        double before = world.totalSystemEnergy();
        for (int t = 0; t < 50; t++) {
            world.step();
        }
        double after = world.totalSystemEnergy();

        assertTrue(after > before, "algae growth should add energy to the system");
    }
}
