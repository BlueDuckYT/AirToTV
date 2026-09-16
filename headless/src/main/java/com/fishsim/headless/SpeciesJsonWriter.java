package com.fishsim.headless;

import com.fishsim.sim.species.Species;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Writes {@code species.json} (SPEC.md §8): the phylogenetic tree as a flat list of
 * {@link SpeciesSummary} entries, id order (so index == id, same convention as
 * {@code SpeciesTracker.allSpecies()}).
 */
final class SpeciesJsonWriter {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private SpeciesJsonWriter() {
    }

    static void write(Path path, List<Species> allSpecies) throws IOException {
        List<SpeciesSummary> summaries = new ArrayList<>(allSpecies.size());
        for (Species species : allSpecies) {
            summaries.add(SpeciesSummary.from(species));
        }
        Files.writeString(path, GSON.toJson(summaries));
    }
}
