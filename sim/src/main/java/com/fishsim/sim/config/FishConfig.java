package com.fishsim.sim.config;

/**
 * Tunables for fish movement, energy, and steering (SPEC.md §4.1, §4.3, §4.6 stage 1). None of
 * this is gene-driven yet — every fish uses the same values until Milestone 3 adds a genome.
 */
public final class FishConfig {

    /** Fish spawned at world creation, placed at uniform-random positions. */
    public int initialCount = 200;

    /** Uniform body mass until Milestone 3's body-length gene drives it. */
    public double bodyMass = 1.0;

    public double startingEnergy = 5.0;

    /** Ticks a fish can live before dying of old age. */
    public long maxAgeTicks = 30_000;

    public double maxSpeed = 60.0;
    public double maxAcceleration = 90.0;

    /** Fraction of velocity kept each tick after drag; 1 = no drag, 0 = stops instantly. */
    public double dragRetentionPerTick = 0.96;

    /** Basal metabolism per tick = metabolismRate * mass^0.75 (Kleiber's law, SPEC.md §4.1). */
    public double metabolismRate = 0.01;

    /** Movement cost per tick = movementCostCoefficient * speed^2 * mass (SPEC.md §4.1). */
    public double movementCostCoefficient = 0.00008;

    /** How far (world units) a fish scans the algae grid for the richest nearby cell. */
    public double senseRadius = 60.0;

    /** Minimum cell energy worth bothering to seek out or eat. */
    public double eatThreshold = 1.0;

    /** Max energy a fish can strip from its current cell per tick. */
    public double eatRate = 1.0;

    /** Fraction of eaten energy actually retained; the rest is digestion loss, not created. */
    public double digestionEfficiency = 0.7;

    /** Personal-space radius for the soft fish-fish separation steering force. */
    public double separationRadius = 15.0;

    /** Spatial hash cell size for neighbor queries; should cover the largest interaction radius. */
    public double spatialCellSize = 60.0;

    public double wanderWeight = 30.0;
    /**
     * Std. dev. (radians) of the per-tick random walk applied to each fish's wander heading.
     * Kept small: velocity only builds up over several ticks (see dragRetentionPerTick), so a
     * heading that re-randomizes every tick (a large value here) fights its own drag and nets
     * out to slow, jittery motion instead of a coherent swimming direction.
     */
    public double wanderJitter = 0.15;
    public double seekFoodWeight = 50.0;
    public double separationWeight = 100.0;

    public void validate() {
        requireNonNegative("fish.initialCount", initialCount);
        requirePositive("fish.bodyMass", bodyMass);
        requireNonNegative("fish.startingEnergy", startingEnergy);
        requirePositive("fish.maxAgeTicks", maxAgeTicks);
        requirePositive("fish.maxSpeed", maxSpeed);
        requirePositive("fish.maxAcceleration", maxAcceleration);
        requireRange01("fish.dragRetentionPerTick", dragRetentionPerTick);
        requireNonNegative("fish.metabolismRate", metabolismRate);
        requireNonNegative("fish.movementCostCoefficient", movementCostCoefficient);
        requirePositive("fish.senseRadius", senseRadius);
        requireNonNegative("fish.eatThreshold", eatThreshold);
        requireNonNegative("fish.eatRate", eatRate);
        requireRange01("fish.digestionEfficiency", digestionEfficiency);
        requirePositive("fish.separationRadius", separationRadius);
        requirePositive("fish.spatialCellSize", spatialCellSize);
        requireNonNegative("fish.wanderWeight", wanderWeight);
        requireNonNegative("fish.wanderJitter", wanderJitter);
        requireNonNegative("fish.seekFoodWeight", seekFoodWeight);
        requireNonNegative("fish.separationWeight", separationWeight);
    }

    private static void requirePositive(String name, double value) {
        if (!(value > 0)) {
            throw new IllegalArgumentException(name + " must be positive, was " + value);
        }
    }

    private static void requireNonNegative(String name, double value) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must not be negative, was " + value);
        }
    }

    private static void requireRange01(String name, double value) {
        if (value < 0 || value > 1) {
            throw new IllegalArgumentException(name + " must be within [0, 1], was " + value);
        }
    }
}
