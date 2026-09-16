package com.fishsim.sim.species;

/**
 * Procedural pseudo-Latin two-word species names (SPEC.md §6), e.g. "Chromopisces rubrensis". A
 * pure function of the species id (not the RNG): deterministic without consuming/perturbing the
 * simulation's random stream, and trivially reproducible for a given id.
 */
final class SpeciesNamer {

    private static final String[] GENUS_STEMS = {
        "Chromo", "Aqua", "Branchi", "Squam", "Fenestr", "Lumin", "Pisci", "Ocell",
        "Spin", "Velox", "Profund", "Glaci", "Corall", "Umbr", "Abyss", "Nit",
    };
    private static final String[] GENUS_SUFFIXES = {"pisces", "ichthys", "gaster", "opsis"};

    private static final String[] SPECIES_STEMS = {
        "vulgar", "rubr", "cyane", "aur", "vir", "ocell", "spinos", "veloc",
        "profund", "littor", "magn", "parv", "nigr", "candid", "fluvi", "pelag",
    };
    private static final String[] SPECIES_SUFFIXES = {"is", "us", "a", "ensis", "ii"};

    private SpeciesNamer() {
    }

    static String generate(int speciesId) {
        // A cheap, well-distributed integer hash (splitmix32-style) so consecutive ids don't
        // produce visibly-patterned names.
        int h = speciesId * 0x9E3779B1;
        h ^= h >>> 15;
        h *= 0x85EBCA6B;
        h ^= h >>> 13;

        String genus = pick(GENUS_STEMS, h) + pick(GENUS_SUFFIXES, h >>> 8);
        String species = pick(SPECIES_STEMS, h >>> 16) + pick(SPECIES_SUFFIXES, h >>> 24);
        return genus + " " + species;
    }

    private static String pick(String[] options, int bits) {
        int index = Math.floorMod(bits, options.length);
        return options[index];
    }
}
