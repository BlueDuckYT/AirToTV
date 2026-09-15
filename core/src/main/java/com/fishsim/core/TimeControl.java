package com.fishsim.core;

/**
 * UI-facing time control state (SPEC.md §3.2 / §7.2): pause, single-step, speed multipliers,
 * and a Max mode that runs as many ticks as fit in a real-time budget each frame.
 */
final class TimeControl {

    enum Mode {
        PAUSED(0),
        X1(1),
        X2(2),
        X5(5),
        X10(10),
        MAX(0);

        final double multiplier;

        Mode(double multiplier) {
            this.multiplier = multiplier;
        }
    }

    // Starts running rather than paused: a static first frame reads as "broken", not "waiting
    // for input" (see docs/DECISIONS.md). Space still pauses immediately if that's not wanted.
    private Mode mode = Mode.X1;
    private boolean stepRequested = false;

    Mode mode() {
        return mode;
    }

    void setMode(Mode mode) {
        this.mode = mode;
    }

    void togglePause() {
        mode = (mode == Mode.PAUSED) ? Mode.X1 : Mode.PAUSED;
    }

    double speedMultiplier() {
        return mode.multiplier;
    }

    /** Only meaningful while {@link Mode#PAUSED}; ignored otherwise. */
    void requestStep() {
        stepRequested = true;
    }

    boolean consumeStep() {
        boolean requested = stepRequested;
        stepRequested = false;
        return requested;
    }
}
