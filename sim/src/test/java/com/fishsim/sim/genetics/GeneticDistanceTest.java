package com.fishsim.sim.genetics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SPEC.md §11: "Genetic distance is symmetric, zero for identical genomes, and normalized." */
class GeneticDistanceTest {

    private static GeneRegistry twoGeneRegistry() {
        GeneRegistry registry = new GeneRegistry();
        registry.register(new GeneDef("a", "A", "test", 0f, 10f, 0f, 1f, ""));
        registry.register(new GeneDef("b", "B", "test", -5f, 5f, 0f, 1f, ""));
        return registry;
    }

    @Test
    void zeroForIdenticalGenomes() {
        GeneRegistry registry = twoGeneRegistry();
        Genome a = new Genome(new float[]{3f, -2f});
        Genome b = new Genome(new float[]{3f, -2f});

        assertEquals(0.0, GeneticDistance.distance(a, b, registry), 1e-9);
    }

    @Test
    void isSymmetric() {
        GeneRegistry registry = twoGeneRegistry();
        Genome a = new Genome(new float[]{1f, -3f});
        Genome b = new Genome(new float[]{9f, 4f});

        assertEquals(GeneticDistance.distance(a, b, registry), GeneticDistance.distance(b, a, registry), 1e-9);
    }

    @Test
    void isNormalizedToZeroOneForOppositeExtremes() {
        GeneRegistry registry = twoGeneRegistry();
        Genome min = new Genome(new float[]{0f, -5f});
        Genome max = new Genome(new float[]{10f, 5f});

        // Both genes maximally different (range-normalized diff = 1 each) -> overall distance 1.
        assertEquals(1.0, GeneticDistance.distance(min, max, registry), 1e-9);
    }

    @Test
    void staysWithinZeroOneForArbitraryValues() {
        GeneRegistry registry = twoGeneRegistry();
        Genome a = new Genome(new float[]{2f, 4f});
        Genome b = new Genome(new float[]{8f, -5f});

        double d = GeneticDistance.distance(a, b, registry);
        assertTrue(d >= 0.0 && d <= 1.0, "distance out of [0,1]: " + d);
    }
}
