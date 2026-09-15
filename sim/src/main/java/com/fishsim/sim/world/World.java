package com.fishsim.sim.world;

import com.fishsim.sim.config.SimConfig;
import com.fishsim.sim.ecology.AlgaeGrid;
import com.fishsim.sim.fish.FishPopulation;
import com.fishsim.sim.fish.FishSystem;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.Genome;
import com.fishsim.sim.rng.Rng;

/**
 * The simulation root. Pure Java, zero LibGDX dependency (SPEC.md §3.1) — this must be
 * constructible and steppable from a unit test, the headless CLI, or behind the renderer.
 *
 * The renderer (core) is only ever allowed to read this via its public getters and to submit
 * commands applied at tick boundaries; it must never mutate world state directly (SPEC.md §3.1).
 * There is no command queue yet since nothing produces commands until later milestones.
 */
public final class World {

    private final SimConfig config;
    private final Rng rng;
    private final AlgaeGrid algae;
    private final FishPopulation fish;
    private final FishSystem fishSystem;
    private long tick = 0;

    // A running mix of tick count, RNG draws, and now population/energy state, folded together
    // every tick. Its only purpose is to give the determinism test (SPEC.md §3.3, §11) something
    // concrete to compare: two worlds built from the same seed+config must produce the same hash
    // after the same number of ticks.
    private long stateHash;

    public World(SimConfig config, long seed) {
        this.config = config;
        this.rng = new Rng(seed);
        this.algae = new AlgaeGrid(config.worldWidth, config.worldHeight, config.algae);
        this.fish = new FishPopulation(Math.max(64, config.fish.initialCount));
        this.fishSystem = new FishSystem(config.worldWidth, config.worldHeight, config.fish);
        this.stateHash = seed;

        for (int i = 0; i < config.fish.initialCount; i++) {
            double x = rng.nextDouble(0, config.worldWidth);
            double y = rng.nextDouble(0, config.worldHeight);
            // Founders start at the registry defaults (not mutated); variation enters the
            // population from generation 1 onward via reproduction (SPEC.md §4.7).
            fish.spawn(x, y, config.fish.startingEnergy, Genome.defaults(GeneRegistry.STANDARD));
        }
    }

    /** Advances the simulation by exactly one fixed tick. */
    public void step() {
        tick++;

        algae.step(config.algae);
        fishSystem.step(fish, algae, config.fish, config.genetics, rng, 1.0 / config.tickRate);

        long draw = rng.nextLong();
        stateHash = mix(stateHash ^ draw, tick);
        stateHash = mix(stateHash ^ fish.count(), Double.doubleToLongBits(fish.totalEnergy()));
        stateHash = mix(stateHash, Double.doubleToLongBits(algae.totalEnergy()));
    }

    private static long mix(long a, long b) {
        // SplitMix64 finalizer, a cheap well-distributed bit mixer.
        long z = a + b + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    public long getTick() {
        return tick;
    }

    public long stateHash() {
        return stateHash;
    }

    public SimConfig getConfig() {
        return config;
    }

    public AlgaeGrid getAlgae() {
        return algae;
    }

    public FishPopulation getFish() {
        return fish;
    }

    /** Total energy currently held by fish plus algae — a debug conservation check (SPEC.md §4.1). */
    public double totalSystemEnergy() {
        return fish.totalEnergy() + algae.totalEnergy();
    }

    /** The world's own RNG. Subsystems that need their own stream should call {@link Rng#split()}. */
    public Rng getRng() {
        return rng;
    }
}
