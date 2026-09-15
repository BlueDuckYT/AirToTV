package com.fishsim.sim.ecology;

import com.fishsim.sim.config.AlgaeConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlgaeGridTest {

    @Test
    void growthApproachesCapButNeverExceedsIt() {
        AlgaeConfig config = new AlgaeConfig();
        config.cellSize = 10;
        config.maxEnergyPerCell = 5.0;
        config.growthRate = 1.0;
        config.spreadRate = 0;
        config.initialFillFraction = 0;
        AlgaeGrid grid = new AlgaeGrid(100, 100, config);

        for (int i = 0; i < 500; i++) {
            grid.step(config);
        }

        for (int cy = 0; cy < grid.gridHeight(); cy++) {
            for (int cx = 0; cx < grid.gridWidth(); cx++) {
                double e = grid.energyAt(cx, cy);
                assertTrue(e <= config.maxEnergyPerCell + 1e-9, "cell exceeded cap: " + e);
            }
        }
        assertTrue(grid.energyAt(0, 0) > config.maxEnergyPerCell * 0.99);
    }

    @Test
    void diffusionConservesTotalEnergyExactly() {
        AlgaeConfig config = new AlgaeConfig();
        config.cellSize = 10;
        config.maxEnergyPerCell = 100.0;
        config.growthRate = 0; // isolate diffusion
        config.spreadRate = 0.2;
        config.initialFillFraction = 0.5;
        AlgaeGrid grid = new AlgaeGrid(50, 50, config); // 5x5 grid, uniformly filled

        // Create an uneven distribution (a uniform grid has no gradient to diffuse) by eating
        // asymmetrically out of a few cells, then check diffusion alone conserves the total.
        grid.consume(0, 0, 30.0);
        grid.consume(2, 3, 15.0);
        grid.consume(4, 4, 40.0);
        double before = grid.totalEnergy();

        for (int i = 0; i < 50; i++) {
            grid.step(config); // growthRate 0, spreadRate 0.2: pure diffusion
        }
        double after = grid.totalEnergy();

        assertEquals(before, after, 1e-6, "diffusion must conserve total energy exactly");
    }

    @Test
    void consumeNeverTakesMoreThanAvailable() {
        AlgaeConfig config = new AlgaeConfig();
        config.cellSize = 10;
        config.maxEnergyPerCell = 5.0;
        config.initialFillFraction = 0.2; // 1.0 energy per cell
        AlgaeGrid grid = new AlgaeGrid(50, 50, config);

        double taken = grid.consume(0, 0, 1000.0);

        assertEquals(1.0, taken, 1e-9);
        assertEquals(0.0, grid.energyAt(0, 0), 1e-9);
    }

    @Test
    void worldPositionMapsToExpectedCell() {
        AlgaeConfig config = new AlgaeConfig();
        config.cellSize = 10;
        AlgaeGrid grid = new AlgaeGrid(100, 100, config);

        assertEquals(0, grid.cellX(5));
        assertEquals(1, grid.cellX(15));
        assertEquals(9, grid.cellX(1000)); // clamped to last valid column
    }
}
