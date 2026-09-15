package com.fishsim.sim.environment;

import com.fishsim.sim.config.BiomeSpec;

/** Resolved, immutable runtime form of a {@link BiomeSpec} (its color parsed to an int for matching). */
public final class Biome {

    public final String id;
    public final int mapColorRgb;
    public final double temperature;
    public final double light;
    public final double foodGrowthMultiplier;
    public final double currentX;
    public final double currentY;
    public final float backgroundHue;

    public Biome(BiomeSpec spec) {
        this.id = spec.id;
        this.mapColorRgb = parseHexColor(spec.mapColor);
        this.temperature = spec.temperature;
        this.light = spec.light;
        this.foodGrowthMultiplier = spec.foodGrowthMultiplier;
        this.currentX = spec.currentX;
        this.currentY = spec.currentY;
        this.backgroundHue = spec.backgroundHue;
    }

    static int parseHexColor(String hex) {
        String cleaned = hex.startsWith("#") ? hex.substring(1) : hex;
        if (cleaned.length() != 6) {
            throw new IllegalArgumentException("expected a #RRGGBB color, got: " + hex);
        }
        return Integer.parseInt(cleaned, 16) & 0xFFFFFF;
    }
}
