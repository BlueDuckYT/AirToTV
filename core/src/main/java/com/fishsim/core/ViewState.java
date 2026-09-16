package com.fishsim.core;

/**
 * Shared, mutable UI state (SPEC.md §7.2/§7.3): which fish/species is selected, which overlay is
 * active, which panel toggles are on. A plain data holder read and written directly by input
 * handling, renderers, and UI panels alike — simpler than threading a dozen individual callbacks
 * between them, and there's exactly one instance, owned by {@link FishSimApp}.
 */
final class ViewState {

    static final long NO_SELECTION = -1L;

    /** Fish color mode (SPEC.md §7.2: "toggle overlays: natural colors, species colors, diet"). */
    enum ColorMode {
        NATURAL, SPECIES, DIET
    }

    long selectedFishId = NO_SELECTION;
    boolean followSelected = false;

    ColorMode colorMode = ColorMode.NATURAL;
    boolean showFoodDensity = true;
    boolean showTemperature = false;
    boolean showVisionCones = false;
    boolean showSpatialGrid = false;

    boolean hideUi = false;
    boolean cinematic = false;
    boolean recording = false;

    /** SPEC.md §10: "a lightweight profiler overlay showing time spent in sensing, behavior, physics, ecology, speciation, and rendering." */
    boolean showProfiler = false;

    /** Which species the phylogenetic tree panel highlights; independent of fish selection. */
    int selectedSpeciesId = -1;

    /** Which gene the trait graph and histogram panels currently plot. */
    int selectedGeneIndex = 0;
    boolean traitPerSpeciesSnapshot = false;

    boolean hasSelection() {
        return selectedFishId != NO_SELECTION;
    }

    void clearSelection() {
        selectedFishId = NO_SELECTION;
        followSelected = false;
    }
}
