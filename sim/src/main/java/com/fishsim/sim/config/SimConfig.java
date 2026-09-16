package com.fishsim.sim.config;

/**
 * All tunable simulation numbers, loaded from JSON (SPEC.md §3.4). No magic numbers belong in
 * sim logic; add a field here (with a matching entry in docs/CONFIG.md) instead.
 *
 * Plain fields with default values so a config JSON can omit any field it doesn't care about
 * (Gson leaves missing fields at their Java default / this class's field initializer).
 */
public final class SimConfig {

    /** Simulated ticks per simulated second. Fixed timestep (SPEC.md §3.2). */
    public double tickRate = 30.0;

    /** World bounds in world units. */
    public double worldWidth = 1000.0;
    public double worldHeight = 1000.0;

    /** Default RNG seed, used when nothing overrides it (e.g. a --seed CLI flag). */
    public long seed = 1L;

    /**
     * Safety cap on how many ticks a single real-time frame is allowed to simulate before
     * giving up and letting the render loop catch up, so a slow frame (or a debugger pause)
     * can't spiral into simulating forever ("spiral of death").
     */
    public int maxTicksPerFrame = 10;

    /** How often (ticks) {@code World}'s in-memory {@code PopulationHistory} samples (SPEC.md §7.3 graphs). */
    public long historySampleIntervalTicks = 20;

    /** Ring-buffer capacity for {@code PopulationHistory}; older samples are dropped once full. */
    public int historyMaxSamples = 3000;

    /**
     * SPEC.md §9 "autosave option at intervals": how often (ticks) a launcher with a known output
     * location should call {@code World.save(...)}. {@code World} itself has no filesystem
     * awareness (SPEC.md §3.1) and doesn't act on this directly — {@code HeadlessRunner} is what
     * actually autosaves, using this as its interval. {@code 0} disables autosaving.
     */
    public long autosaveIntervalTicks = 0;

    public AlgaeConfig algae = new AlgaeConfig();
    public FishConfig fish = new FishConfig();
    public GeneticsConfig genetics = new GeneticsConfig();
    public EnvironmentConfig environment = new EnvironmentConfig();
    public SpeciesConfig species = new SpeciesConfig();
    public BrainConfig brain = new BrainConfig();
    public EventsConfig events = new EventsConfig();

    public void validate() {
        if (tickRate <= 0) {
            throw new IllegalArgumentException("tickRate must be positive, was " + tickRate);
        }
        if (worldWidth <= 0 || worldHeight <= 0) {
            throw new IllegalArgumentException(
                "worldWidth/worldHeight must be positive, was " + worldWidth + "x" + worldHeight);
        }
        if (maxTicksPerFrame <= 0) {
            throw new IllegalArgumentException("maxTicksPerFrame must be positive, was " + maxTicksPerFrame);
        }
        if (historySampleIntervalTicks <= 0) {
            throw new IllegalArgumentException("historySampleIntervalTicks must be positive, was " + historySampleIntervalTicks);
        }
        if (historyMaxSamples <= 0) {
            throw new IllegalArgumentException("historyMaxSamples must be positive, was " + historyMaxSamples);
        }
        if (autosaveIntervalTicks < 0) {
            throw new IllegalArgumentException("autosaveIntervalTicks must not be negative, was " + autosaveIntervalTicks);
        }
        algae.validate();
        fish.validate();
        genetics.validate();
        environment.validate();
        species.validate();
        brain.validate();
        events.validate();
    }
}
