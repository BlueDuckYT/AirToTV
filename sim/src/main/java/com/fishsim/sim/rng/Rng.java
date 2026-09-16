package com.fishsim.sim.rng;

/**
 * The single deterministic random source for the simulation (SPEC.md §3.3).
 * Never use {@code Math.random()} or {@code new Random()} anywhere in {@code sim}.
 *
 * A single-state SplitMix64 generator (Steele, Lea &amp; Flood) — the same finalizer constants
 * {@code World.mix()} already uses for state hashing, reused here for consistency. Chosen over
 * (and replacing, as of Milestone 10) {@code java.util.SplittableRandom}, which uses the same
 * underlying algorithm but exposes no way to read or restore its internal state: SPEC.md §9's
 * save/load requires persisting "RNG state" to a file and getting identical results after
 * loading, which is impossible without a generator whose state is a plain, capturable value (see
 * {@link #captureState()}/{@link #fromState(RngState)} and {@code docs/DECISIONS.md} for why the
 * earlier {@code SplittableRandom}-based version couldn't support this).
 *
 * {@link #split()} draws one raw value from this stream to seed an independent child — not the
 * per-stream-gamma technique {@code SplittableRandom} itself uses internally, which needs more
 * machinery to implement correctly. Two streams sharing the same fixed increment but different
 * starting points can in principle overlap within the shared 2^64 period, but the probability of
 * that happening within any realistic run's draw count is negligible (astronomically below
 * anything else this simulation's imprecision comes from) — an accepted tradeoff for a
 * non-cryptographic simulation RNG, not a correctness bug.
 */
public final class Rng {

    private static final long GOLDEN_GAMMA = 0x9E3779B97F4A7C15L;

    private long state;

    // No native nextGaussian(); cache the spare value from the Box-Muller pair so consecutive
    // calls don't waste a draw. Part of the persisted state (see RngState) so a save/load
    // boundary landing between a Box-Muller pair doesn't lose the spare and diverge afterward.
    private double spareGaussian;
    private boolean hasSpareGaussian;

    public Rng(long seed) {
        this.state = seed;
    }

    private Rng(long state, double spareGaussian, boolean hasSpareGaussian) {
        this.state = state;
        this.spareGaussian = spareGaussian;
        this.hasSpareGaussian = hasSpareGaussian;
    }

    /** Advances the generator and returns the next raw 64-bit value — every other method derives from this. */
    private long nextRaw() {
        state += GOLDEN_GAMMA;
        long z = state;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** Returns an independent, deterministic child stream. */
    public Rng split() {
        return new Rng(nextRaw());
    }

    public int nextInt(int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("bound must be positive, was " + bound);
        }
        return (int) ((nextRaw() >>> 1) % bound);
    }

    public int nextInt(int origin, int bound) {
        if (bound <= origin) {
            throw new IllegalArgumentException("bound must be greater than origin");
        }
        return origin + nextInt(bound - origin);
    }

    public long nextLong() {
        return nextRaw();
    }

    /** Uniform in [0, 1), from the high 53 bits of a raw draw (matches a double's mantissa precision). */
    public double nextDouble() {
        return (nextRaw() >>> 11) * 0x1.0p-53;
    }

    public double nextDouble(double origin, double bound) {
        return origin + nextDouble() * (bound - origin);
    }

    public float nextFloat() {
        return (float) nextDouble();
    }

    public boolean nextBoolean() {
        return nextRaw() < 0;
    }

    /** Standard normal draw (mean 0, stddev 1) via the Box-Muller transform. */
    public double nextGaussian() {
        if (hasSpareGaussian) {
            hasSpareGaussian = false;
            return spareGaussian;
        }
        double u, v, s;
        do {
            u = nextDouble() * 2 - 1;
            v = nextDouble() * 2 - 1;
            s = u * u + v * v;
        } while (s >= 1 || s == 0);
        double mul = Math.sqrt(-2 * Math.log(s) / s);
        spareGaussian = v * mul;
        hasSpareGaussian = true;
        return u * mul;
    }

    /** Captures everything needed to resume this exact stream later (SPEC.md §9). */
    public RngState captureState() {
        return new RngState(state, spareGaussian, hasSpareGaussian);
    }

    /** Reconstructs a stream that continues exactly where {@link #captureState()} left off. */
    public static Rng fromState(RngState rngState) {
        return new Rng(rngState.state, rngState.spareGaussian, rngState.hasSpareGaussian);
    }

    /** Plain data — Gson-serializable the same way every other saved/config value in this project is. */
    public static final class RngState {
        public final long state;
        public final double spareGaussian;
        public final boolean hasSpareGaussian;

        public RngState(long state, double spareGaussian, boolean hasSpareGaussian) {
            this.state = state;
            this.spareGaussian = spareGaussian;
            this.hasSpareGaussian = hasSpareGaussian;
        }
    }
}
