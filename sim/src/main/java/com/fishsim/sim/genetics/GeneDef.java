package com.fishsim.sim.genetics;

/**
 * One entry in the {@link GeneRegistry} (SPEC.md §5.1): a gene's identity, valid range, default,
 * and mutation scale. Adding a gene means adding one of these plus the code that expresses it
 * (docs/GENES.md documents what that code does and what it costs).
 */
public final class GeneDef {

    public final String id;
    public final String displayName;
    public final String category;
    public final float min;
    public final float max;
    public final float defaultValue;
    /** Std. dev. of the Gaussian noise added on an ordinary mutation of this gene. */
    public final float mutationScale;
    public final String description;

    public GeneDef(String id, String displayName, String category, float min, float max,
                    float defaultValue, float mutationScale, String description) {
        if (max <= min) {
            throw new IllegalArgumentException(id + ": max must be > min (" + max + " <= " + min + ")");
        }
        if (defaultValue < min || defaultValue > max) {
            throw new IllegalArgumentException(id + ": default " + defaultValue + " outside [" + min + ", " + max + "]");
        }
        this.id = id;
        this.displayName = displayName;
        this.category = category;
        this.min = min;
        this.max = max;
        this.defaultValue = defaultValue;
        this.mutationScale = mutationScale;
        this.description = description;
    }

    public float range() {
        return max - min;
    }

    public float clamp(float value) {
        return Math.min(Math.max(value, min), max);
    }
}
