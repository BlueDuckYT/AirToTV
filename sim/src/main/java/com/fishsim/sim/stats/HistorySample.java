package com.fishsim.sim.stats;

/**
 * One point in {@link PopulationHistory} (SPEC.md §7.3: population graph, trait graph). Immutable
 * so a caller (the UI) can hold onto a reference across frames without it changing underneath it.
 */
public final class HistorySample {

    public final long tick;
    public final int fishCount;
    public final double algaeEnergy;
    public final double systemEnergy;

    /** Parallel arrays: species id at index k had population {@code speciesPopulations[k]} at this tick. */
    public final int[] speciesIds;
    public final int[] speciesPopulations;

    /** Population mean of each registry gene, indexed the same as {@code GeneRegistry.STANDARD}. */
    public final float[] geneMeans;

    HistorySample(long tick, int fishCount, double algaeEnergy, double systemEnergy,
                  int[] speciesIds, int[] speciesPopulations, float[] geneMeans) {
        this.tick = tick;
        this.fishCount = fishCount;
        this.algaeEnergy = algaeEnergy;
        this.systemEnergy = systemEnergy;
        this.speciesIds = speciesIds;
        this.speciesPopulations = speciesPopulations;
        this.geneMeans = geneMeans;
    }
}
