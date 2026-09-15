package com.fishsim.sim.config;

/** Mutation tunables (SPEC.md §4.7). */
public final class GeneticsConfig {

    /** Per-gene probability of mutating at all, on each reproduction event. */
    public double mutationRate = 0.1;

    /** Of the genes that do mutate, the fraction that get a rare large-effect mutation instead. */
    public double rareMutationChance = 0.01;

    /** Multiplier applied to a gene's mutationScale for a rare mutation (helps escape local optima). */
    public double rareMutationScaleMultiplier = 5.0;

    public void validate() {
        requireRange01("genetics.mutationRate", mutationRate);
        requireRange01("genetics.rareMutationChance", rareMutationChance);
        if (rareMutationScaleMultiplier < 1) {
            throw new IllegalArgumentException(
                "genetics.rareMutationScaleMultiplier must be >= 1, was " + rareMutationScaleMultiplier);
        }
    }

    private static void requireRange01(String name, double value) {
        if (value < 0 || value > 1) {
            throw new IllegalArgumentException(name + " must be within [0, 1], was " + value);
        }
    }
}
