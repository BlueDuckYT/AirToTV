package com.fishsim.sim.environment;

import com.fishsim.sim.config.BarrierSpec;

/** Runtime barrier: a rectangle fish can't enter while {@link #active}, toggleable (vicariance events, SPEC.md §4.9). */
public final class Barrier {

    public final String id;
    public final double minX;
    public final double minY;
    public final double maxX;
    public final double maxY;
    private boolean active;

    public Barrier(BarrierSpec spec) {
        this.id = spec.id;
        this.minX = spec.minX;
        this.minY = spec.minY;
        this.maxX = spec.maxX;
        this.maxY = spec.maxY;
        this.active = spec.active;
    }

    public boolean contains(double x, double y) {
        return active && x >= minX && x <= maxX && y >= minY && y <= maxY;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }
}
