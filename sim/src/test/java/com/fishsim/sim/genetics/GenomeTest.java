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

    /** SPEC.md §11: "Crossover produces valid genomes." SPEC.md §4.7: blended crossover. */
    @Test
    void crossoverStaysWithinEachParentsRangeAndBothGeneRanges() {
        GeneRegistry registry = new GeneRegistry();
        registry.register(new GeneDef("g", "G", "test", -10f, 10f, 0f, 1f, ""));

        Genome low = new Genome(new float[]{-5f});
        Genome high = new Genome(new float[]{7f});
        Rng rng = new Rng(1);

        for (int i = 0; i < 1000; i++) {
            Genome child = low.crossoverWith(high, rng);
            float value = child.get(0);
            assertTrue(value >= -5f && value <= 7f,
                "blended value should stay between the two parents' values: " + value);
        }
    }

    @Test
    void crossoverOfIdenticalGenomesReturnsTheSameValue() {
        GeneRegistry registry = new GeneRegistry();
        registry.register(new GeneDef("g", "G", "test", -10f, 10f, 3f, 1f, ""));

        Genome genome = Genome.defaults(registry);
        Genome child = genome.crossoverWith(genome, new Rng(1));

        assertEquals(3f, child.get(0), 1e-6f);
    }

    @Test
    void crossoverBlendsEachGeneIndependently() {
        // Two genes with maximally different parent values; over many crossovers the blend
        // weight should vary per gene, not be locked to one weight for the whole genome.
        Genome a = new Genome(new float[]{0f, 0f});
        Genome b = new Genome(new float[]{10f, 10f});
        Rng rng = new Rng(1);

        boolean sawGenesDivergeInOneChild = false;
        for (int i = 0; i < 200; i++) {
            Genome child = a.crossoverWith(b, rng);
            if (Math.abs(child.get(0) - child.get(1)) > 0.5f) {
                sawGenesDivergeInOneChild = true;
                break;
            }
        }
        assertTrue(sawGenesDivergeInOneChild,
            "expected at least one child where the two genes got different blend weights");
    }
}
