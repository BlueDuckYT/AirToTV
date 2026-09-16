package com.fishsim.headless;

import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.species.Species;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The JSON shape of one entry in {@code species.json} (SPEC.md §8/§6): "species ID, parent
 * species, birth tick, extinction tick, peak population, representative genome". A dedicated DTO
 * rather than serializing {@link Species} directly, so the output format is an intentional
 * public contract, not whatever {@link Species}'s internal fields happen to be.
 */
final class SpeciesSummary {

    final int id;
    final String name;
    final int parentSpeciesId;
    final long birthTick;
    final Long extinctionTick; // null while still alive, so the JSON field is absent/null, not -1
    final int peakPopulation;
    final int currentPopulation;
    final float colorHue;
    final Map<String, Float> representativeGenome;

    private SpeciesSummary(int id, String name, int parentSpeciesId, long birthTick, Long extinctionTick,
                            int peakPopulation, int currentPopulation, float colorHue,
                            Map<String, Float> representativeGenome) {
        this.id = id;
        this.name = name;
        this.parentSpeciesId = parentSpeciesId;
        this.birthTick = birthTick;
        this.extinctionTick = extinctionTick;
        this.peakPopulation = peakPopulation;
        this.currentPopulation = currentPopulation;
        this.colorHue = colorHue;
        this.representativeGenome = representativeGenome;
    }

    static SpeciesSummary from(Species species) {
        Map<String, Float> genome = new LinkedHashMap<>();
        float[] representative = species.representativeGenome();
        for (int g = 0; g < representative.length; g++) {
            genome.put(GeneRegistry.STANDARD.get(g).id, representative[g]);
        }
        Long extinctionTick = species.isExtinct() ? species.extinctionTick() : null;
        return new SpeciesSummary(species.id, species.name, species.parentSpeciesId, species.birthTick,
            extinctionTick, species.peakPopulation(), species.currentPopulation(), species.colorHue, genome);
    }
}
