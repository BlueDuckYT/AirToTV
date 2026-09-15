package com.fishsim.sim.config;

/**
 * A rectangular barrier (SPEC.md §4.9): fish cannot enter it while {@link #active}. A wall "with
 * a gap" is just two barriers with a space between them — no separate gap parameter needed.
 * {@code active} can be toggled at runtime ({@code World}/{@code BarrierSet}) to script a
 * vicariance event (split a population, let it diverge, reconnect it).
 */
public final class BarrierSpec {

    public String id = "";
    public double minX;
    public double minY;
    public double maxX;
    public double maxY;
    public boolean active = true;

    public void validate() {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("barrier id must not be empty");
        }
        if (maxX <= minX || maxY <= minY) {
            throw new IllegalArgumentException(
                "barrier " + id + ": max must be > min (got [" + minX + "," + maxX + "] x [" + minY + "," + maxY + "])");
        }
    }
}
