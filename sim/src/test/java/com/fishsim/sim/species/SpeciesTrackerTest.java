package com.fishsim.sim.species;

import com.fishsim.sim.config.SpeciesConfig;
import com.fishsim.sim.fish.FishPopulation;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.Genome;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SPEC.md §11: "Speciation: synthetic populations with two clearly separated gene clusters are
 * detected as two species," plus phylogeny recording (SPEC.md §6).
 */
class SpeciesTrackerTest {

    private static Genome genomeWith(int geneIndex, float value) {
        float[] values = GeneRegistry.STANDARD.defaults();
        values[geneIndex] = value;
        return new Genome(values);
    }

    /**
     * Diverges on two genes instead of one. GeneticDistance normalizes by {@code registry.size()}
     * (see docs/DECISIONS.md), so a single maxed-out gene's contribution to normalized distance
     * shrinks every time a new gene is added to the registry — this project adds one almost every
     * milestone. A single-gene divergence sized to just barely clear today's threshold is exactly
     * the kind of test that silently breaks the next time an unrelated gene is added (as
     * {@code bodyLength}-only divergence here did when {@code fleeDistance} became gene #23,
     * without changing anything about bodyLength or this test's own intent). Diverging on two
     * widely-ranged genes keeps enough margin to absorb a reasonable amount of future growth.
     */
    private static Genome genomeWithTwo(int geneIndexA, float valueA, int geneIndexB, float valueB) {
        float[] values = GeneRegistry.STANDARD.defaults();
        values[geneIndexA] = valueA;
        values[geneIndexB] = valueB;
        return new Genome(values);
    }

    private static FishPopulation twoClustersFifty(float valueA, float valueB) {
        FishPopulation fish = new FishPopulation(100);
        for (int i = 0; i < 50; i++) {
            fish.spawn(0, 0, 10, genomeWith(GeneRegistry.BODY_LENGTH_INDEX, valueA));
        }
        for (int i = 0; i < 50; i++) {
            fish.spawn(0, 0, 10, genomeWith(GeneRegistry.BODY_LENGTH_INDEX, valueB));
        }
        return fish;
    }

    @Test
    void twoClearlySeparatedClustersAreDetectedAsTwoSpecies() {
        // bodyLength range is [0.4, 2.5]; the registry min/max are about as separated as a
        // single gene can be, comfortably clearing any reasonable compatibilityThreshold.
        float min = GeneRegistry.STANDARD.get(GeneRegistry.BODY_LENGTH_INDEX).min;
        float max = GeneRegistry.STANDARD.get(GeneRegistry.BODY_LENGTH_INDEX).max;
        FishPopulation fish = twoClustersFifty(min, max);

        SpeciesConfig config = new SpeciesConfig();
        config.compatibilityThreshold = 0.15;
        SpeciesTracker tracker = new SpeciesTracker();
        tracker.maybeRecluster(1, fish, config);

        assertEquals(2, tracker.livingSpeciesCount(),
            "two clearly separated clusters should form exactly two species");

        int speciesOfFirstCluster = fish.speciesId(0);
        int speciesOfSecondCluster = fish.speciesId(50);
        assertNotEquals(speciesOfFirstCluster, speciesOfSecondCluster);
        for (int i = 0; i < 50; i++) {
            assertEquals(speciesOfFirstCluster, fish.speciesId(i), "all of cluster A should share one species");
        }
        for (int i = 50; i < 100; i++) {
            assertEquals(speciesOfSecondCluster, fish.speciesId(i), "all of cluster B should share one species");
        }
    }

    @Test
    void oneUniformPopulationFormsOneSpecies() {
        FishPopulation fish = new FishPopulation(50);
        for (int i = 0; i < 50; i++) {
            fish.spawn(0, 0, 10, Genome.defaults(GeneRegistry.STANDARD));
        }

        SpeciesTracker tracker = new SpeciesTracker();
        tracker.maybeRecluster(1, fish, new SpeciesConfig());

        assertEquals(1, tracker.livingSpeciesCount());
    }

    @Test
    void newSpeciesRecordsTheFoundingFishsBirthSpeciesAsItsParent() {
        SpeciesConfig config = new SpeciesConfig();
        config.compatibilityThreshold = 0.15;
        SpeciesTracker tracker = new SpeciesTracker();

        // First pass: bootstrap one species from a uniform population.
        FishPopulation fish = new FishPopulation(50);
        for (int i = 0; i < 20; i++) {
            fish.spawn(0, 0, 10, Genome.defaults(GeneRegistry.STANDARD));
        }
        tracker.maybeRecluster(1, fish, config);
        int rootSpeciesId = fish.speciesId(0);
        assertEquals(Species.NO_PARENT, tracker.allSpecies().get(rootSpeciesId).parentSpeciesId);

        // A new fish "born" from a parent of that species (birthSpeciesId set at spawn time),
        // but genetically far enough from the root species' representative to found a new one.
        // Diverges on two genes (see genomeWithTwo's doc) for margin that survives future registry
        // growth, not just today's gene count.
        float bodyLengthMax = GeneRegistry.STANDARD.get(GeneRegistry.BODY_LENGTH_INDEX).max;
        float maturityAgeMax = GeneRegistry.STANDARD.get(GeneRegistry.MATURITY_AGE_INDEX).max;
        int divergent = fish.spawn(0, 0, 10,
            genomeWithTwo(GeneRegistry.BODY_LENGTH_INDEX, bodyLengthMax, GeneRegistry.MATURITY_AGE_INDEX, maturityAgeMax),
            fish.fishId(0), FishPopulation.NO_PARENT, fish.generation(0) + 1, rootSpeciesId);

        tracker.maybeRecluster(config.reclusterIntervalTicks, fish, config);

        int newSpeciesId = fish.speciesId(divergent);
        assertNotEquals(rootSpeciesId, newSpeciesId, "the divergent fish should have founded a new species");
        assertEquals(rootSpeciesId, tracker.allSpecies().get(newSpeciesId).parentSpeciesId,
            "the new species' parent should be the founding fish's birthSpeciesId");
    }

    @Test
    void extinctionIsRecordedWhenASpeciesPopulationDropsToZero() {
        SpeciesConfig config = new SpeciesConfig();
        FishPopulation fish = new FishPopulation(10);
        int i = fish.spawn(0, 0, 10, Genome.defaults(GeneRegistry.STANDARD));

        SpeciesTracker tracker = new SpeciesTracker();
        tracker.maybeRecluster(1, fish, config);
        int speciesId = fish.speciesId(i);
        assertTrue(!tracker.allSpecies().get(speciesId).isExtinct());

        fish.remove(i); // the only member dies
        tracker.maybeRecluster(config.reclusterIntervalTicks, fish, config);

        Species species = tracker.allSpecies().get(speciesId);
        assertTrue(species.isExtinct());
        assertEquals(config.reclusterIntervalTicks, species.extinctionTick());

        boolean loggedExtinction = false;
        for (SpeciesEvent event : tracker.events()) {
            if (event.message.contains("extinct")) {
                loggedExtinction = true;
            }
        }
        assertTrue(loggedExtinction, "extinction should be logged as a notable event (SPEC.md §6)");
    }

    @Test
    void peakPopulationTracksTheHighestCountEverSeen() {
        SpeciesConfig config = new SpeciesConfig();
        FishPopulation fish = new FishPopulation(20);
        for (int i = 0; i < 10; i++) {
            fish.spawn(0, 0, 10, Genome.defaults(GeneRegistry.STANDARD));
        }
        SpeciesTracker tracker = new SpeciesTracker();
        tracker.maybeRecluster(1, fish, config);
        int speciesId = fish.speciesId(0);
        assertEquals(10, tracker.allSpecies().get(speciesId).peakPopulation());

        fish.remove(0);
        fish.remove(0);
        tracker.maybeRecluster(config.reclusterIntervalTicks, fish, config);

        assertEquals(8, tracker.allSpecies().get(speciesId).currentPopulation());
        assertEquals(10, tracker.allSpecies().get(speciesId).peakPopulation(),
            "peak should stay at the highest ever seen, not drop with current population");
    }

    @Test
    void speciesNamesAreDeterministicAndDistinctAcrossIds() {
        SpeciesConfig config = new SpeciesConfig();
        config.compatibilityThreshold = 0.15;
        SpeciesTracker tracker = new SpeciesTracker();

        float min = GeneRegistry.STANDARD.get(GeneRegistry.BODY_LENGTH_INDEX).min;
        float max = GeneRegistry.STANDARD.get(GeneRegistry.BODY_LENGTH_INDEX).max;
        FishPopulation fish = twoClustersFifty(min, max);
        tracker.maybeRecluster(1, fish, config);

        List<Species> species = tracker.allSpecies();
        assertEquals(2, species.size());
        assertNotEquals(species.get(0).name, species.get(1).name);
        assertTrue(species.get(0).name.contains(" "), "expected a two-word pseudo-Latin name");
    }
}
