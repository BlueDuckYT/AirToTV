package com.fishsim.sim.time;

/**
 * Converts irregular real-time frame deltas into a whole number of fixed simulation ticks
 * (SPEC.md §3.2), the standard "accumulator" pattern. Kept in {@code sim} (not {@code core})
 * because it's pure math a renderer drives but doesn't own, and it's easy to unit test here.
 *
 * Leftover time that doesn't add up to a full tick carries over to the next call. A frame
 * that took too long in real time (a debugger breakpoint, a GC pause) is capped at
 * {@code maxStepsPerFrame} ticks so the simulation can't spiral into permanently trying to
 * catch up ("spiral of death").
 */
public final class FixedTimestepAccumulator {

    private final double tickSeconds;
    private final int maxStepsPerFrame;
    private double accumulator = 0.0;

    public FixedTimestepAccumulator(double tickRate, int maxStepsPerFrame) {
        if (tickRate <= 0) {
            throw new IllegalArgumentException("tickRate must be positive, was " + tickRate);
        }
        if (maxStepsPerFrame <= 0) {
            throw new IllegalArgumentException("maxStepsPerFrame must be positive, was " + maxStepsPerFrame);
        }
        this.tickSeconds = 1.0 / tickRate;
        this.maxStepsPerFrame = maxStepsPerFrame;
    }

    /**
     * @param realDeltaSeconds wall-clock seconds since the last frame
     * @param speedMultiplier  simulated seconds per real second (1x, 2x, 5x, 10x, ...); 0 pauses
     * @return the number of ticks the caller should now run, already capped and consumed from
     *         the accumulator
     */
    public int accumulate(double realDeltaSeconds, double speedMultiplier) {
        if (realDeltaSeconds < 0) {
            throw new IllegalArgumentException("realDeltaSeconds must not be negative, was " + realDeltaSeconds);
        }
        accumulator += realDeltaSeconds * speedMultiplier;
        int steps = (int) Math.floor(accumulator / tickSeconds);
        if (steps > maxStepsPerFrame) {
            steps = maxStepsPerFrame;
            // Drop the backlog we're choosing not to simulate rather than let it balloon and
            // cause a burst of steps on a later, ordinary frame.
            accumulator = 0.0;
        } else {
            accumulator -= steps * tickSeconds;
        }
        return steps;
    }

    public double tickSeconds() {
        return tickSeconds;
    }

    public void reset() {
        accumulator = 0.0;
    }
}
