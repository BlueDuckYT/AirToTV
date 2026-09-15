package com.fishsim.sim.fish;

import com.fishsim.sim.config.AlgaeConfig;
import com.fishsim.sim.config.FishConfig;
import com.fishsim.sim.ecology.AlgaeGrid;
import com.fishsim.sim.rng.Rng;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FishSystemTest {

    private static final double WORLD_SIZE = 200.0;

    @Test
    void fishStarvesToDeathWithNoFood() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.growthRate = 0;
        algaeConfig.spreadRate = 0;
        algaeConfig.initialFillFraction = 0; // no food anywhere
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);

        FishConfig fishConfig = new FishConfig();
        fishConfig.maxAgeTicks = 1_000_000; // don't let old age confound the starvation check
        fishConfig.startingEnergy = 2.0;
        fishConfig.metabolismRate = 0.05; // metabolism alone will drain this fish

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(WORLD_SIZE / 2, WORLD_SIZE / 2, fishConfig.startingEnergy, fishConfig.bodyMass);

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);

        int tick = 0;
        while (fish.count() > 0 && tick < 10_000) {
            system.step(fish, algae, fishConfig, rng, 1.0 / 30.0);
            tick++;
        }

        assertEquals(0, fish.count(), "fish should have starved to death");
    }

    @Test
    void fishSurvivesManyTicksWithAbundantFood() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.growthRate = 5.0;
        algaeConfig.spreadRate = 0;
        algaeConfig.maxEnergyPerCell = 100.0;
        algaeConfig.initialFillFraction = 1.0;
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);

        FishConfig fishConfig = new FishConfig();
        fishConfig.maxAgeTicks = 1_000_000;
        fishConfig.startingEnergy = 20.0;
        fishConfig.eatRate = 10.0;
        fishConfig.digestionEfficiency = 0.9;
        fishConfig.metabolismRate = 0.001;
        fishConfig.movementCostCoefficient = 0.0001;

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(WORLD_SIZE / 2, WORLD_SIZE / 2, fishConfig.startingEnergy, fishConfig.bodyMass);

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);

        for (int t = 0; t < 5000; t++) {
            system.step(fish, algae, fishConfig, rng, 1.0 / 30.0);
        }

        assertEquals(1, fish.count(), "well-fed fish should not have died");
        assertTrue(fish.energy(0) > fishConfig.startingEnergy, "well-fed fish should have net gained energy");
    }

    @Test
    void fishNeverLeavesWorldBounds() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);

        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 500; // aggressive wandering to press against the walls
        fishConfig.maxAcceleration = 1000;
        fishConfig.maxSpeed = 200;

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(5, 5, fishConfig.startingEnergy, fishConfig.bodyMass); // start near a corner

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(42);

        for (int t = 0; t < 2000 && fish.count() > 0; t++) {
            system.step(fish, algae, fishConfig, rng, 1.0 / 30.0);
            if (fish.count() > 0) {
                assertTrue(fish.x(0) >= 0 && fish.x(0) <= WORLD_SIZE, "x out of bounds: " + fish.x(0));
                assertTrue(fish.y(0) >= 0 && fish.y(0) <= WORLD_SIZE, "y out of bounds: " + fish.y(0));
            }
        }
    }
}
