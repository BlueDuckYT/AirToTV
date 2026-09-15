package com.fishsim.sim.environment;

import com.fishsim.sim.config.BiomeSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BiomeMapTest {

    private static BiomeSpec biome(String id, String hexColor) {
        BiomeSpec spec = new BiomeSpec();
        spec.id = id;
        spec.mapColor = hexColor;
        return spec;
    }

    /** Writes a 2x1 PNG: left pixel red, right pixel blue. */
    private static Path writeTwoColorImage(Path dir) throws IOException {
        BufferedImage image = new BufferedImage(2, 1, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, 0xFF0000);
        image.setRGB(1, 0, 0x0000FF);
        Path path = dir.resolve("map.png");
        ImageIO.write(image, "png", path.toFile());
        return path;
    }

    @Test
    void pixelsMapToMatchingBiomesByExactColor(@TempDir Path dir) throws IOException {
        Path image = writeTwoColorImage(dir);
        Biome red = new Biome(biome("shallow", "#FF0000"));
        Biome blue = new Biome(biome("deep", "#0000FF"));

        // World is 200 wide; image is 2px wide, so each pixel covers 100 world units.
        BiomeMap map = BiomeMap.loadFromImage(image, List.of(red, blue), 200, 100);

        assertEquals("shallow", map.biomeAt(10, 50).id);
        assertEquals("shallow", map.biomeAt(99, 50).id);
        assertEquals("deep", map.biomeAt(101, 50).id);
        assertEquals("deep", map.biomeAt(190, 50).id);
    }

    @Test
    void matchesNearestColorForAntiAliasedPixels(@TempDir Path dir) throws IOException {
        // A pixel that's close to red but not exact (simulating PNG export artifacts).
        BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, 0xFE0101);
        Path path = dir.resolve("map.png");
        ImageIO.write(image, "png", path.toFile());

        Biome red = new Biome(biome("shallow", "#FF0000"));
        Biome blue = new Biome(biome("deep", "#0000FF"));
        BiomeMap map = BiomeMap.loadFromImage(path, List.of(red, blue), 100, 100);

        assertEquals("shallow", map.biomeAt(50, 50).id);
    }

    @Test
    void gridDimensionsMatchImagePixelDimensions(@TempDir Path dir) throws IOException {
        Path image = writeTwoColorImage(dir);
        Biome red = new Biome(biome("shallow", "#FF0000"));
        Biome blue = new Biome(biome("deep", "#0000FF"));

        BiomeMap map = BiomeMap.loadFromImage(image, List.of(red, blue), 200, 100);

        assertEquals(2, map.gridWidth());
        assertEquals(1, map.gridHeight());
    }

    @Test
    void uniformMapReturnsTheSameBiomeEverywhere() {
        Biome openWater = new Biome(biome("open-water", "#123456"));
        BiomeMap map = BiomeMap.uniform(openWater, 500, 500);

        assertEquals("open-water", map.biomeAt(0, 0).id);
        assertEquals("open-water", map.biomeAt(499, 499).id);
        assertEquals("open-water", map.biomeAt(250, 10).id);
    }

    @Test
    void missingImageFileThrows(@TempDir Path dir) {
        Path missing = dir.resolve("does-not-exist.png");
        Biome placeholder = new Biome(biome("x", "#000000"));
        assertThrows(RuntimeException.class, () -> BiomeMap.loadFromImage(missing, List.of(placeholder), 100, 100));
    }
}
