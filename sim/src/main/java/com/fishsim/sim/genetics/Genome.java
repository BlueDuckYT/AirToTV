package com.fishsim.sim.genetics;

import com.fishsim.sim.config.GeneticsConfig;
import com.fishsim.sim.rng.Rng;

/**
 * A haploid genome: one {@code float} per {@link GeneRegistry} entry, in registry order
 * (SPEC.md §5.1). Diploidy is a possible later extension; nothing here assumes haploid beyond
 * "one value per gene," so it shouldn't require a rewrite.
 */
public final class Genome {

    private final float[] values;

    public Genome(float[] values) {
        this.values = values;
    }

    public static Genome defaults(GeneRegistry registry) {
        return new Genome(registry.defaults());
    }

    public float get(int geneIndex) {
        return values[geneIndex];
    }

    public int size() {
        return values.length;
    }

    /**
     * Clone + mutate (SPEC.md §4.7 asexual reproduction): each gene independently has a
     * {@code mutationRate} chance to mutate, by adding Gaussian noise scaled by that gene's
     * {@code mutationScale} (or, rarely, a much larger multiple of it, so evolution has an
     * escape hatch from local optima), clamped back to the gene's range.
     */
    public Genome mutate(GeneRegistry registry, GeneticsConfig config, Rng rng) {
        float[] child = values.clone();
        for (int i = 0; i < child.length; i++) {
            if (rng.nextDouble() >= config.mutationRate) {
                continue;
            }
            GeneDef def = registry.get(i);
            double scale = def.mutationScale;
            if (rng.nextDouble() < config.rareMutationChance) {
                scale *= config.rareMutationScaleMultiplier;
            }
            float delta = (float) (rng.nextGaussian() * scale);
            child[i] = def.clamp(child[i] + delta);
        }
        return new Genome(child);
    }

    /**
     * Blended crossover (SPEC.md §4.7 sexual reproduction: "uniform or blended crossover of
     * parent genomes, then mutation" — this is the blended kind). Each gene independently gets
     * its own random blend weight between the two parents, rather than one weight for the whole
     * genome, so a child isn't just "80% parent A" — it can inherit mostly-A on one trait and
     * mostly-B on another. Mutation is a separate step ({@link #mutate}), same as asexual
     * reproduction, so both paths share one mutation implementation.
     */
    public Genome crossoverWith(Genome other, Rng rng) {
        float[] child = new float[values.length];
        for (int i = 0; i < child.length; i++) {
            float weight = (float) rng.nextDouble();
            child[i] = values[i] * weight + other.values[i] * (1 - weight);
        }
        return new Genome(child);
    }
}
