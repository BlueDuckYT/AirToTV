package com.fishsim.sim.species;

/** A notable phylogeny event (SPEC.md §6): new species, extinction, ... */
public final class SpeciesEvent {

    public final long tick;
    public final String message;

    SpeciesEvent(long tick, String message) {
        this.tick = tick;
        this.message = message;
    }

    @Override
    public String toString() {
        return "[tick " + tick + "] " + message;
    }
}
