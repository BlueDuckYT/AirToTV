package com.fishsim.sim.environment;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;

/**
 * A grid of {@link Biome}s loaded from a PNG (SPEC.md §4.9's suggested map format): each pixel's
 * color is matched to the nearest registered biome's {@code mapColor}. The image's own pixel
 * dimensions become the biome grid's resolution — independent of the algae grid's cell size, so
 * a coarse hand-painted map can still sit under a much finer food grid.
 *
 * Uses {@code javax.imageio} (part of the JDK's {@code java.desktop} module, not LibGDX), so this
 * stays legal in {@code sim} (SPEC.md §3.1: sim must never depend on LibGDX).
 */
public final class BiomeMap {

    private final int gridWidth;
    private final int gridHeight;
    private final double worldWidth;
    private final double worldHeight;
    private final Biome[] cells; // row-major, index = cy * gridWidth + cx

    private BiomeMap(int gridWidth, int gridHeight, double worldWidth, double worldHeight, Biome[] cells) {
        this.gridWidth = gridWidth;
        this.gridHeight = gridHeight;
        this.worldWidth = worldWidth;
        this.worldHeight = worldHeight;
        this.cells = cells;
    }

    public static BiomeMap loadFromImage(Path imagePath, List<Biome> biomes, double worldWidth, double worldHeight) {
        if (biomes.isEmpty()) {
            throw new IllegalArgumentException("need at least one biome to match map colors against");
        }
        BufferedImage image;
        try {
            image = ImageIO.read(imagePath.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read map image: " + imagePath, e);
        }
        if (image == null) {
            throw new IllegalArgumentException("Not a readable image (unsupported format?): " + imagePath);
        }

        int width = image.getWidth();
        int height = image.getHeight();
        Biome[] cells = new Biome[width * height];
        for (int py = 0; py < height; py++) {
            for (int px = 0; px < width; px++) {
                int rgb = image.getRGB(px, py) & 0xFFFFFF;
                cells[py * width + px] = nearestBiome(rgb, biomes);
            }
        }
        return new BiomeMap(width, height, worldWidth, worldHeight, cells);
    }

    /** For tests and synthetic worlds: skip image I/O, fill every cell with one biome. */
    public static BiomeMap uniform(Biome biome, double worldWidth, double worldHeight) {
        Biome[] cells = {biome};
        return new BiomeMap(1, 1, worldWidth, worldHeight, cells);
    }

    private static Biome nearestBiome(int rgb, List<Biome> biomes) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;

        Biome best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (Biome biome : biomes) {
            int br = (biome.mapColorRgb >> 16) & 0xFF;
            int bg = (biome.mapColorRgb >> 8) & 0xFF;
            int bb = biome.mapColorRgb & 0xFF;
            int dr = r - br;
            int dg = g - bg;
            int db = b - bb;
            int distance = dr * dr + dg * dg + db * db;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = biome;
            }
        }
        return best;
    }

    public Biome biomeAt(double worldX, double worldY) {
        int cx = clamp((int) (worldX / worldWidth * gridWidth), 0, gridWidth - 1);
        int cy = clamp((int) (worldY / worldHeight * gridHeight), 0, gridHeight - 1);
        return cells[cy * gridWidth + cx];
    }

    public int gridWidth() {
        return gridWidth;
    }

    public int gridHeight() {
        return gridHeight;
    }

    private static int clamp(int v, int min, int max) {
        return Math.min(Math.max(v, min), max);
    }
}
