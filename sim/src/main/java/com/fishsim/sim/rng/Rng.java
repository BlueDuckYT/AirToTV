package com.fishsim.sim.rng;

import java.util.SplittableRandom;

/**
 * The single deterministic random source for the simulation (SPEC.md §3.3).
 * Never use {@code Math.random()} or {@code new Random()} anywhere in {@code sim}.
 *
 * Wraps {@link SplittableRandom} rather than {@code java.util.Random}: it is faster,
 * has a well-defined splittable algorithm, and {@link #split()} lets subsystems (a fish,
 * a region) get their own independent, still-deterministic stream without the draw order
 * of unrelated subsystems perturbing each other.
 */
public final class Rng {

    private final SplittableRandom random;

    // SplittableRandom has no nextGaussian(); cache the spare value from the Box-Muller pair
    // so consecutive calls don't waste a draw.
    private double spareGaussian;
    private boolean hasSpareGaussian;

    public Rng(long seed) {
        this.random = new SplittableRandom(seed);
    }

    private Rng(SplittableRandom random) {
        this.random = random;
    }

    /** Returns an independent, deterministic child stream. */
    public Rng split() {
        return new Rng(random.split());
    }

    public int nextInt(int bound) {
        return random.nextInt(bound);
    }

    public int nextInt(int origin, int bound) {
        return random.nextInt(origin, bound);
    }

    public long nextLong() {
        return random.nextLong();
    }

    public double nextDouble() {
        return random.nextDouble();
    }

    public double nextDouble(double origin, double bound) {
        return random.nextDouble(origin, bound);
    }

    public float nextFloat() {
        // SplittableRandom has no nextFloat(); derive one from the same 53-bit double stream.
        return (float) random.nextDouble();
    }

    public boolean nextBoolean() {
        return random.nextBoolean();
    }

    /** Standard normal draw (mean 0, stddev 1) via the Box-Muller transform. */
    public double nextGaussian() {
        if (hasSpareGaussian) {
            hasSpareGaussian = false;
            return spareGaussian;
        }
        double u, v, s;
        do {
            u = random.nextDouble() * 2 - 1;
            v = random.nextDouble() * 2 - 1;
            s = u * u + v * v;
        } while (s >= 1 || s == 0);
        double mul = Math.sqrt(-2 * Math.log(s) / s);
        spareGaussian = v * mul;
        hasSpareGaussian = true;
        return u * mul;
    }
}
