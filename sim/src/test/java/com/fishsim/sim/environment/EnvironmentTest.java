package com.fishsim.sim.environment;

import com.fishsim.sim.config.BarrierSpec;
import com.fishsim.sim.config.BiomeSpec;
import com.fishsim.sim.config.EnvironmentConfig;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EnvironmentTest {

    private static Environment environmentWith(BiomeSpec biomeSpec, EnvironmentConfig config, double worldSize) {
        Biome biome = new Biome(biomeSpec);
        BiomeMap map = BiomeMap.uniform(biome, worldSize, worldSize);
        BarrierSet barriers = new BarrierSet(config.barriers);
        return new Environment(map, barriers, config);
    }

    @Test
    void temperatureDropsLinearlyWithDepth() {
        BiomeSpec spec = new BiomeSpec();
        spec.temperature = 20.0;
        EnvironmentConfig config = new EnvironmentConfig();
        config.temperatureDropPerUnitDepth = 0.1;
        Environment env = environmentWith(spec, config, 1000);

        assertEquals(20.0, env.temperatureAt(5, 0), 1e-9);
        assertEquals(10.0, env.temperatureAt(5, 100), 1e-9);
        assertEquals(0.0, env.temperatureAt(5, 200), 1e-9);
    }

    @Test
    void lightAttenuatesExponentiallyWithDepthAndNeverGoesNegative() {
        BiomeSpec spec = new BiomeSpec();
        spec.light = 1.0;
        EnvironmentConfig config = new EnvironmentConfig();
        config.lightAttenuationPerUnitDepth = 0.01;
        Environment env = environmentWith(spec, config, 10000);

        assertEquals(1.0, env.lightAt(5, 0), 1e-9);
        assertTrue(env.lightAt(5, 100) < 1.0);
        assertTrue(env.lightAt(5, 100) > 0.0);
        // exp(-0.01*2000) = exp(-20) =~ 2e-9: still representable, nowhere near double underflow
        // (unlike an astronomically deep y, where exponential decay legitimately underflows to
        // exactly 0.0 in floating point — that's not a bug, just outside a meaningful depth range).
        assertTrue(env.lightAt(5, 2000) > 0.0, "exponential decay should approach but not reach zero at a plausible depth");
        assertTrue(env.lightAt(5, 2000) < 1e-6);
    }

    @Test
    void currentComesFromTheBiome() {
        BiomeSpec spec = new BiomeSpec();
        spec.currentX = 3.0;
        spec.currentY = -1.5;
        Environment env = environmentWith(spec, new EnvironmentConfig(), 100);

        assertEquals(3.0, env.currentXAt(50, 50), 1e-9);
        assertEquals(-1.5, env.currentYAt(50, 50), 1e-9);
    }

    @Test
    void algaeGrowthMultiplierComesFromTheBiome() {
        BiomeSpec spec = new BiomeSpec();
        spec.foodGrowthMultiplier = 2.5;
        Environment env = environmentWith(spec, new EnvironmentConfig(), 100);

        assertEquals(2.5, env.algaeGrowthMultiplierAt(50, 50), 1e-9);
    }

    @Test
    void blocksMovementDelegatesToBarriers() {
        BarrierSpec wall = new BarrierSpec();
        wall.id = "wall";
        wall.minX = 10;
        wall.minY = 10;
        wall.maxX = 20;
        wall.maxY = 20;
        EnvironmentConfig config = new EnvironmentConfig();
        config.barriers = List.of(wall);
        Environment env = environmentWith(new BiomeSpec(), config, 100);

        assertTrue(env.blocksMovement(15, 15));
        assertFalse(env.blocksMovement(50, 50));
    }
}
