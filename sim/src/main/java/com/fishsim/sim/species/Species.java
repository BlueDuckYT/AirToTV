package com.fishsim.sim.species;

/**
 * One node in the phylogenetic tree (SPEC.md §6): "species ID, parent species, birth tick,
 * extinction tick, peak population, representative genome snapshots over time." The
 * representative genome is a running centroid, not a fixed snapshot — see {@link SpeciesTracker}.
 */
public final class Species {

    /** Not a real species id; means "no parent" (a founder lineage with nothing recorded before it). */
    public static final int NO_PARENT = -1;

    public final int id;
    public final int parentSpeciesId;
    public final long birthTick;
    public final String name;
    /** Stable hue [0,1] for overlays (SPEC.md §6), derived deterministically from id — not evolved, not random per run. */
    public final float colorHue;

    /** -1 while still alive; set the first reclustering pass its population reaches (and stays at) zero. */
    long extinctionTick = -1;
    int peakPopulation = 0;
    int currentPopulation = 0;
    float[] representativeGenome;

    Species(int id, int parentSpeciesId, long birthTick, String name, float colorHue, float[] initialRepresentative) {
        this.id = id;
        this.parentSpeciesId = parentSpeciesId;
        this.birthTick = birthTick;
        this.name = name;
        this.colorHue = colorHue;
        this.representativeGenome = initialRepresentative;
    }

    public long extinctionTick() {
        return extinctionTick;
    }

    public boolean isExtinct() {
        return extinctionTick >= 0;
    }

    public int peakPopulation() {
        return peakPopulation;
    }

    public int currentPopulation() {
        return currentPopulation;
    }

    public float[] representativeGenome() {
        return representativeGenome;
    }
}
