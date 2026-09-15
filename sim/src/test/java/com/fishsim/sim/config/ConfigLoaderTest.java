package com.fishsim.sim.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ConfigLoaderTest {

    @Test
    void loadsAllFieldsFromJson() throws URISyntaxException {
        Path path = Path.of(getClass().getClassLoader().getResource("test-config.json").toURI());

        SimConfig config = ConfigLoader.load(path);

        assertEquals(60.0, config.tickRate);
        assertEquals(500.0, config.worldWidth);
        assertEquals(250.0, config.worldHeight);
        assertEquals(123L, config.seed);
        assertEquals(5, config.maxTicksPerFrame);
    }

    @Test
    void missingFieldsFallBackToDefaults() throws IOException {
        Path path = Files.createTempFile("partial-config", ".json");
        Files.writeString(path, "{ \"seed\": 999 }");

        SimConfig config = ConfigLoader.load(path);

        assertEquals(999L, config.seed);
        assertEquals(new SimConfig().tickRate, config.tickRate);
        assertEquals(new SimConfig().worldWidth, config.worldWidth);
    }

    @Test
    void rejectsNonPositiveTickRate(@TempDir Path dir) throws IOException {
        Path path = dir.resolve("bad-config.json");
        Files.writeString(path, "{ \"tickRate\": 0 }");

        assertThrows(IllegalArgumentException.class, () -> ConfigLoader.load(path));
    }

    @Test
    void missingFileThrowsConfigLoadException() {
        Path path = Path.of("does/not/exist.json");

        assertThrows(ConfigLoader.ConfigLoadException.class, () -> ConfigLoader.load(path));
    }
}
