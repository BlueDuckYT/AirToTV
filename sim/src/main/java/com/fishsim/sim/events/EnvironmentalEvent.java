package com.fishsim.sim.events;

/** A notable environmental event (SPEC.md §4.9/§6): a scripted food boom/crash starting or ending, or a disaster striking. */
public final class EnvironmentalEvent {

    public final long tick;
    public final String message;

    EnvironmentalEvent(long tick, String message) {
        this.tick = tick;
        this.message = message;
    }

    @Override
    public String toString() {
        return "[tick " + tick + "] " + message;
    }
}
