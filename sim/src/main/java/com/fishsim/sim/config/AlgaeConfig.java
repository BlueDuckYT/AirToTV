package com.fishsim.sim.config;

/** Tunables for the algae/plankton grid (SPEC.md §4.2). */
public final class AlgaeConfig {

    /** Grid cell size in world units. */
    public double cellSize = 20.0;

    /** Energy capacity of a single cell; growth asymptotically approaches this. */
    public double maxEnergyPerCell = 10.0;

    /** Energy a cell gains per tick, scaled down as it nears {@link #maxEnergyPerCell}. */
    public double growthRate = 0.05;

    /**
     * Fraction of the difference between adjacent cells exchanged each tick ("spreads to
     * neighbors", SPEC.md §4.2). Implemented as an exact energy-conserving flux between cell
     * pairs (see AlgaeGrid), so this only redistributes existing energy, never creates it.
     * 0 disables diffusion.
     */
    public double spreadRate = 0.05;

    /** Fraction of {@link #maxEnergyPerCell} each cell starts with. */
    public double initialFillFraction = 0.5;

    public void validate() {
        if (cellSize <= 0) {
            throw new IllegalArgumentException("algae.cellSize must be positive, was " + cellSize);
        }
        if (maxEnergyPerCell <= 0) {
            throw new IllegalArgumentException("algae.maxEnergyPerCell must be positive, was " + maxEnergyPerCell);
        }
        if (growthRate < 0) {
            throw new IllegalArgumentException("algae.growthRate must not be negative, was " + growthRate);
        }
        if (spreadRate < 0 || spreadRate > 0.25) {
            throw new IllegalArgumentException(
                "algae.spreadRate must be within [0, 0.25] (higher risks overshooting a"
                    + " neighbor's cap within one tick), was " + spreadRate);
        }
        if (initialFillFraction < 0 || initialFillFraction > 1) {
            throw new IllegalArgumentException(
                "algae.initialFillFraction must be within [0, 1], was " + initialFillFraction);
        }
    }
}
