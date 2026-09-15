package com.fishsim.sim.world;

import com.fishsim.sim.config.SimConfig;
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
    private long tick = 0;

    // A running mix of tick count and RNG draws, folded together every tick. Its only purpose
    // right now is to give the determinism test (SPEC.md §3.3, §11) something concrete to
    // compare: two worlds built from the same seed+config must produce the same hash after the
    // same number of ticks. Real per-tick systems (ecology, movement, ...) will fold their own
    // state into this once they exist.
    private long stateHash;

    public World(SimConfig config, long seed) {
        this.config = config;
        this.rng = new Rng(seed);
        this.stateHash = seed;
    }

    /** Advances the simulation by exactly one fixed tick. */
    public void step() {
        tick++;
        long draw = rng.nextLong();
        stateHash = mix(stateHash ^ draw, tick);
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

    /** The world's own RNG. Subsystems that need their own stream should call {@link Rng#split()}. */
    public Rng getRng() {
        return rng;
    }
}
