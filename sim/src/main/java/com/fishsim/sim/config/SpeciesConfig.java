package com.fishsim.sim.config;

/** Tunables for species clustering and phylogeny (SPEC.md §6). */
public final class SpeciesConfig {

    /** Re-cluster the population into species every this many ticks. */
    public long reclusterIntervalTicks = 200;

    /**
     * Genetic distance (SPEC.md §5.2) within which a fish is considered a member of an existing
     * species' cluster (SPEC.md §6: "simple threshold-based clustering against species
     * representatives, similar to NEAT speciation"). A fish matching no existing species founds
     * a new one.
     */
    public double compatibilityThreshold = 0.15;

    public void validate() {
        if (reclusterIntervalTicks <= 0) {
            throw new IllegalArgumentException(
                "species.reclusterIntervalTicks must be positive, was " + reclusterIntervalTicks);
        }
        if (compatibilityThreshold < 0) {
            throw new IllegalArgumentException(
                "species.compatibilityThreshold must not be negative, was " + compatibilityThreshold);
        }
    }
}
