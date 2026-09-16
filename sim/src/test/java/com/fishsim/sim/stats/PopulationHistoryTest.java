package com.fishsim.sim.stats;

import com.fishsim.sim.config.AlgaeConfig;
import com.fishsim.sim.config.SpeciesConfig;
import com.fishsim.sim.ecology.AlgaeGrid;
import com.fishsim.sim.fish.FishPopulation;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.Genome;
import com.fishsim.sim.species.SpeciesTracker;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** SPEC.md §7.3: population/trait graphs need a bounded time series to draw from. */
class PopulationHistoryTest {

    @Test
    void samplesOnlyEveryIntervalTicksAndAlwaysOnTickZero() {
        PopulationHistory history = new PopulationHistory(10, 100);
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(0, 0, 5, Genome.defaults(GeneRegistry.STANDARD));
        AlgaeGrid algae = new AlgaeGrid(100, 100, new AlgaeConfig());
        SpeciesTracker tracker = new SpeciesTracker();

        for (long tick = 0; tick <= 25; tick++) {
            history.maybeSample(tick, fish, algae, tracker);
        }

        // Ticks 0, 10, 20 -> 3 samples.
        assertEquals(3, history.samples().size());
    }

    @Test
    void ringBufferDropsOldestSamplesOnceFull() {
        PopulationHistory history = new PopulationHistory(1, 5);
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(0, 0, 5, Genome.defaults(GeneRegistry.STANDARD));
        AlgaeGrid algae = new AlgaeGrid(100, 100, new AlgaeConfig());
        SpeciesTracker tracker = new SpeciesTracker();

        for (long tick = 0; tick < 50; tick++) {
            history.maybeSample(tick, fish, algae, tracker);
        }

        List<HistorySample> samples = history.samples();
        assertEquals(5, samples.size(), "should never exceed maxSamples");
        assertEquals(45, samples.get(0).tick, "oldest samples should have been dropped");
        assertEquals(49, samples.get(4).tick, "newest sample should be the most recent tick");
    }

    @Test
    void recordsFishCountAndGeneMeansAtSampleTime() {
        PopulationHistory history = new PopulationHistory(1, 10);
        FishPopulation fish = new FishPopulation(4);
        float[] values = GeneRegistry.STANDARD.defaults();
        values[GeneRegistry.BODY_LENGTH_INDEX] = 2f;
        fish.spawn(0, 0, 5, new Genome(values));
        fish.spawn(0, 0, 5, Genome.defaults(GeneRegistry.STANDARD));
        AlgaeGrid algae = new AlgaeGrid(100, 100, new AlgaeConfig());
        SpeciesTracker tracker = new SpeciesTracker();

        history.maybeSample(0, fish, algae, tracker);

        HistorySample sample = history.samples().get(0);
        assertEquals(2, sample.fishCount);
        float expectedMean = (2f + GeneRegistry.STANDARD.get(GeneRegistry.BODY_LENGTH_INDEX).defaultValue) / 2f;
        assertEquals(expectedMean, sample.geneMeans[GeneRegistry.BODY_LENGTH_INDEX], 1e-6f);
    }

    @Test
    void recordsLivingSpeciesPopulationsAfterReclustering() {
        PopulationHistory history = new PopulationHistory(1, 10);
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(0, 0, 5, Genome.defaults(GeneRegistry.STANDARD));
        fish.spawn(0, 0, 5, Genome.defaults(GeneRegistry.STANDARD));
        AlgaeGrid algae = new AlgaeGrid(100, 100, new AlgaeConfig());
        SpeciesTracker tracker = new SpeciesTracker();
        tracker.maybeRecluster(0, fish, new SpeciesConfig());

        history.maybeSample(0, fish, algae, tracker);

        HistorySample sample = history.samples().get(0);
        assertEquals(1, sample.speciesIds.length, "the uniform population should have clustered into one species");
        assertEquals(2, sample.speciesPopulations[0]);
    }

    @Test
    void rejectsNonPositiveConstructorArguments() {
        assertThrows(IllegalArgumentException.class, () -> new PopulationHistory(0, 10));
        assertThrows(IllegalArgumentException.class, () -> new PopulationHistory(10, 0));
    }
}
