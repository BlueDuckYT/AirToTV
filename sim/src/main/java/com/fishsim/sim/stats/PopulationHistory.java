package com.fishsim.sim.stats;

import com.fishsim.sim.ecology.AlgaeGrid;
import com.fishsim.sim.fish.FishPopulation;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.species.Species;
import com.fishsim.sim.species.SpeciesTracker;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A bounded, in-memory time series of {@link HistorySample}s, sampled every {@code
 * sampleIntervalTicks} (SPEC.md §7.3: population graph, trait graph — "average and spread of any
 * selected gene over time"). Distinct from the headless runner's {@code stats.csv}: that writes
 * every sample to disk for a single long run; this keeps a bounded ring buffer in memory for a
 * live UI to redraw every frame, so it caps memory instead of growing for the life of the app.
 *
 * Lives in {@code sim}, not {@code core} (SPEC.md §13 lists {@code sim.stats} as an expected
 * package), since sampling is pure arithmetic over already-public {@code World} state with no
 * rendering dependency — the same reasoning {@code FixedTimestepAccumulator} used.
 */
public final class PopulationHistory {

    private final long sampleIntervalTicks;
    private final int maxSamples;
    private final List<HistorySample> samples = new ArrayList<>();
    private final List<HistorySample> samplesView = Collections.unmodifiableList(samples);

    public PopulationHistory(long sampleIntervalTicks, int maxSamples) {
        if (sampleIntervalTicks <= 0) {
            throw new IllegalArgumentException("sampleIntervalTicks must be positive, was " + sampleIntervalTicks);
        }
        if (maxSamples <= 0) {
            throw new IllegalArgumentException("maxSamples must be positive, was " + maxSamples);
        }
        this.sampleIntervalTicks = sampleIntervalTicks;
        this.maxSamples = maxSamples;
    }

    /** Samples every {@code sampleIntervalTicks} ticks (and always on tick 0); a no-op otherwise. */
    public void maybeSample(long tick, FishPopulation fish, AlgaeGrid algae, SpeciesTracker speciesTracker) {
        if (tick % sampleIntervalTicks != 0) {
            return;
        }
        List<Species> living = speciesTracker.livingSpecies();
        int[] speciesIds = new int[living.size()];
        int[] speciesPopulations = new int[living.size()];
        for (int s = 0; s < living.size(); s++) {
            speciesIds[s] = living.get(s).id;
            speciesPopulations[s] = living.get(s).currentPopulation();
        }

        int geneCount = GeneRegistry.STANDARD.size();
        float[] geneMeans = new float[geneCount];
        int count = fish.count();
        if (count > 0) {
            for (int i = 0; i < count; i++) {
                for (int g = 0; g < geneCount; g++) {
                    geneMeans[g] += fish.genome(i).get(g);
                }
            }
            for (int g = 0; g < geneCount; g++) {
                geneMeans[g] /= count;
            }
        }

        double algaeEnergy = algae.totalEnergy();
        samples.add(new HistorySample(tick, count, algaeEnergy, fish.totalEnergy() + algaeEnergy,
            speciesIds, speciesPopulations, geneMeans));
        if (samples.size() > maxSamples) {
            samples.remove(0);
        }
    }

    /**
     * Oldest to newest; at most {@code maxSamples} entries. A live unmodifiable view, not a copy
     * — cheap to call every frame from the UI, but only valid on the thread that also calls
     * {@link #maybeSample}, same single-threaded assumption as the rest of {@code World}.
     */
    public List<HistorySample> samples() {
        return samplesView;
    }
}
