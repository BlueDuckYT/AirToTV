package com.fishsim.sim.profiling;

/**
 * A lightweight per-phase timer (SPEC.md §10). Primitive {@code long}/{@code double} arrays
 * indexed by {@link Phase#ordinal()} — no boxing, no per-tick allocation, consistent with SPEC.md
 * §10's own "avoid per-tick allocations in hot paths" requirement applying just as much to the
 * profiler itself as to the thing it measures. {@code World} owns one instance and passes it to
 * {@code FishSystem}'s constructor (a one-time wire-up, not a per-{@code step()} parameter) so
 * both can record into the same set of phases; {@code core} records {@link Phase#RENDERING} into
 * the same instance (via {@code World.getProfiler()}) so a single profiler overlay can show every
 * phase, sim and rendering alike, in one place.
 */
public final class TickProfiler {

    /** How much weight the newest sample gets in the running average — smooths frame-to-frame jitter without needing a history buffer. */
    private static final double SMOOTHING = 0.1;

    private final long[] lastNanos = new long[Phase.values().length];
    private final double[] averageNanos = new double[Phase.values().length];

    public void record(Phase phase, long nanos) {
        int i = phase.ordinal();
        lastNanos[i] = nanos;
        averageNanos[i] = averageNanos[i] == 0 ? nanos : averageNanos[i] * (1 - SMOOTHING) + nanos * SMOOTHING;
    }

    public long lastNanos(Phase phase) {
        return lastNanos[phase.ordinal()];
    }

    public double averageNanos(Phase phase) {
        return averageNanos[phase.ordinal()];
    }

    public double averageMillis(Phase phase) {
        return averageNanos(phase) / 1_000_000.0;
    }
}
