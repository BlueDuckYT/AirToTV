package com.fishsim.sim.genetics;

/**
 * Weighted, range-normalized Euclidean distance between two genomes (SPEC.md §5.2). Not used by
 * anything yet — mate compatibility and speciation arrive in Milestone 7 — but built now since
 * it's core genome infrastructure, per SPEC.md §11's determinism/correctness test list.
 */
public final class GeneticDistance {

    private GeneticDistance() {
    }

    /** Equal weight per gene. */
    public static double distance(Genome a, Genome b, GeneRegistry registry) {
        double sum = 0;
        for (int i = 0; i < registry.size(); i++) {
            double range = registry.get(i).range();
            double diff = (a.get(i) - b.get(i)) / range;
            sum += diff * diff;
        }
        return Math.sqrt(sum / registry.size());
    }

    /**
     * @param weights per-gene weight (e.g. so color counts less than diet), same length/order as
     *                the registry; not required to sum to 1
     */
    public static double distance(Genome a, Genome b, GeneRegistry registry, double[] weights) {
        double sum = 0;
        double weightSum = 0;
        for (int i = 0; i < registry.size(); i++) {
            double range = registry.get(i).range();
            double diff = (a.get(i) - b.get(i)) / range;
            sum += weights[i] * diff * diff;
            weightSum += weights[i];
        }
        return weightSum > 0 ? Math.sqrt(sum / weightSum) : 0;
    }
}
