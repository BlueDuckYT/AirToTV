package com.fishsim.sim.genetics;

import com.fishsim.sim.config.GeneticsConfig;
import com.fishsim.sim.rng.Rng;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SPEC.md §11: "Mutation stays within gene ranges; mutation distribution is correct." */
class GenomeTest {

    @Test
    void mutationNeverLeavesGeneRange() {
        GeneRegistry registry = new GeneRegistry();
        int gene = registry.register(new GeneDef("g", "G", "test", -1f, 1f, 0f, 5f, "wide noise, tight range"));
        GeneticsConfig config = new GeneticsConfig();
        config.mutationRate = 1.0; // always mutate, to stress the clamp
        config.rareMutationChance = 0.5;
        config.rareMutationScaleMultiplier = 20.0;

        Genome genome = Genome.defaults(registry);
        Rng rng = new Rng(1);
        for (int i = 0; i < 5000; i++) {
            genome = genome.mutate(registry, config, rng);
            assertTrue(genome.get(gene) >= -1f && genome.get(gene) <= 1f,
                "gene escaped its range: " + genome.get(gene));
        }
    }

    @Test
    void zeroMutationRateNeverChangesGenome() {
        GeneRegistry registry = new GeneRegistry();
        registry.register(new GeneDef("g", "G", "test", -1f, 1f, 0.3f, 0.5f, ""));
        GeneticsConfig config = new GeneticsConfig();
        config.mutationRate = 0.0;

        Genome genome = Genome.defaults(registry);
        Rng rng = new Rng(1);
        Genome child = genome.mutate(registry, config, rng);

        assertEquals(genome.get(0), child.get(0));
    }

    @Test
    void mutationDistributionHasApproximatelyExpectedStdDev() {
        // With mutationRate 1.0 and no rare mutations, each mutation is a single Gaussian draw
        // scaled by mutationScale; the sample std. dev. over many draws should land close to it.
        GeneRegistry registry = new GeneRegistry();
        int gene = registry.register(new GeneDef("g", "G", "test", -1000f, 1000f, 0f, 2.0f, ""));
        GeneticsConfig config = new GeneticsConfig();
        config.mutationRate = 1.0;
        config.rareMutationChance = 0.0;

        Rng rng = new Rng(42);
        int n = 20_000;
        double sum = 0;
        double sumSq = 0;
        Genome previous = Genome.defaults(registry);
        for (int i = 0; i < n; i++) {
            Genome mutated = previous.mutate(registry, config, rng);
            double delta = mutated.get(gene) - previous.get(gene);
            sum += delta;
            sumSq += delta * delta;
            previous = Genome.defaults(registry); // reset each time so deltas aren't autocorrelated
        }
        double mean = sum / n;
        double variance = sumSq / n - mean * mean;
        double stdDev = Math.sqrt(variance);

        assertTrue(Math.abs(mean) < 0.1, "expected ~zero mean, got " + mean);
        assertTrue(Math.abs(stdDev - 2.0) < 0.1, "expected stddev ~2.0, got " + stdDev);
    }
}
