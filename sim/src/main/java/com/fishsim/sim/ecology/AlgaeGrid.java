package com.fishsim.sim.ecology;

import com.fishsim.sim.config.AlgaeConfig;
import com.fishsim.sim.environment.Environment;

import java.util.Arrays;

/**
 * Algae/plankton food grid (SPEC.md §4.2): grows toward a per-cell cap, spreads to neighbors,
 * and is consumed by fish. Stores energy directly (not a separate "density" converted to energy
 * at eating time) — one fewer unit-conversion constant to track, and it's what a cell's value
 * actually means: how much a fish can eat out of it.
 */
public final class AlgaeGrid {

    private final double cellSize;
    private final int gridWidth;
    private final int gridHeight;
    private double[] energy;
    private double[] scratch;

    public AlgaeGrid(double worldWidth, double worldHeight, AlgaeConfig config) {
        this.cellSize = config.cellSize;
        this.gridWidth = Math.max(1, (int) Math.ceil(worldWidth / cellSize));
        this.gridHeight = Math.max(1, (int) Math.ceil(worldHeight / cellSize));
        this.energy = new double[gridWidth * gridHeight];
        this.scratch = new double[gridWidth * gridHeight];
        Arrays.fill(energy, config.maxEnergyPerCell * config.initialFillFraction);
    }

    /** Logistic growth toward the cap, then conservative diffusion to neighboring cells. Uniform growth rate everywhere. */
    public void step(AlgaeConfig config) {
        for (int i = 0; i < energy.length; i++) {
            double e = energy[i] + config.growthRate * (1 - energy[i] / config.maxEnergyPerCell);
            energy[i] = clamp(e, 0, config.maxEnergyPerCell);
        }
        if (config.spreadRate > 0) {
            diffuse(config.spreadRate);
        }
    }

    /** Same as {@link #step(AlgaeConfig)}, but each cell's growth rate is scaled by its biome (SPEC.md §4.9). */
    public void step(AlgaeConfig config, Environment environment) {
        for (int cy = 0; cy < gridHeight; cy++) {
            double worldY = (cy + 0.5) * cellSize;
            int rowBase = cy * gridWidth;
            for (int cx = 0; cx < gridWidth; cx++) {
                double worldX = (cx + 0.5) * cellSize;
                double multiplier = environment.algaeGrowthMultiplierAt(worldX, worldY);
                int i = rowBase + cx;
                double e = energy[i] + config.growthRate * multiplier * (1 - energy[i] / config.maxEnergyPerCell);
                energy[i] = clamp(e, 0, config.maxEnergyPerCell);
            }
        }
        if (config.spreadRate > 0) {
            diffuse(config.spreadRate);
        }
    }

    /**
     * Exact energy-conserving diffusion: visits each grid edge once and moves
     * {@code spreadRate * (energy[neighbor] - energy[cell])} across it. Summed over all edges
     * this nets to zero regardless of grid shape or boundary irregularities, unlike a
     * neighbor-average blur (which only conserves on a grid where every cell has the same
     * number of neighbors).
     */
    private void diffuse(double spreadRate) {
        System.arraycopy(energy, 0, scratch, 0, energy.length);
        for (int cy = 0; cy < gridHeight; cy++) {
            int rowBase = cy * gridWidth;
            for (int cx = 0; cx < gridWidth; cx++) {
                int i = rowBase + cx;
                if (cx + 1 < gridWidth) {
                    exchangeEdge(i, i + 1, spreadRate);
                }
                if (cy + 1 < gridHeight) {
                    exchangeEdge(i, i + gridWidth, spreadRate);
                }
            }
        }
        double[] tmp = energy;
        energy = scratch;
        scratch = tmp;
    }

    private void exchangeEdge(int a, int b, double spreadRate) {
        double flux = spreadRate * (energy[b] - energy[a]);
        scratch[a] += flux;
        scratch[b] -= flux;
    }

    /** Removes up to {@code amount} energy from the cell at ({@code cx}, {@code cy}); returns what was actually taken. */
    public double consume(int cx, int cy, double amount) {
        int i = index(cx, cy);
        double taken = Math.min(energy[i], amount);
        energy[i] -= taken;
        return taken;
    }

    /**
     * Adds up to {@code amount} energy to the cell, capped at {@code maxEnergyPerCell} — the
     * excess is lost (washed away / decomposed elsewhere), not created-then-destroyed elsewhere,
     * so this can't violate energy conservation. Used to return a dead fish's energy as detritus
     * (SPEC.md §4.2/§4.8) rather than letting death simply erase it. Returns how much was
     * actually added.
     */
    public double add(int cx, int cy, double amount, double maxEnergyPerCell) {
        int i = index(cx, cy);
        double before = energy[i];
        double after = Math.min(maxEnergyPerCell, before + amount);
        energy[i] = after;
        return after - before;
    }

    public double energyAt(int cx, int cy) {
        return energy[index(cx, cy)];
    }

    /**
     * Snapshot/restore only (SPEC.md §7.4) — directly overwrites a cell, bypassing growth,
     * diffusion, and eating accounting entirely. Not used anywhere in the normal per-tick
     * simulation flow; every other mutator in this class is capped/conserving by construction
     * (see the class doc), and restoring a previously-captured value doesn't need that.
     */
    public void setEnergyAt(int cx, int cy, double value) {
        energy[index(cx, cy)] = Math.max(0, value);
    }

    public int cellX(double worldX) {
        return clampX((int) Math.floor(worldX / cellSize));
    }

    public int cellY(double worldY) {
        return clampY((int) Math.floor(worldY / cellSize));
    }

    public double totalEnergy() {
        double sum = 0;
        for (double e : energy) {
            sum += e;
        }
        return sum;
    }

    public double cellSize() {
        return cellSize;
    }

    public int gridWidth() {
        return gridWidth;
    }

    public int gridHeight() {
        return gridHeight;
    }

    private int index(int cx, int cy) {
        return clampY(cy) * gridWidth + clampX(cx);
    }

    private int clampX(int cx) {
        return Math.min(Math.max(cx, 0), gridWidth - 1);
    }

    private int clampY(int cy) {
        return Math.min(Math.max(cy, 0), gridHeight - 1);
    }

    private static double clamp(double v, double min, double max) {
        return Math.min(Math.max(v, min), max);
    }
}
