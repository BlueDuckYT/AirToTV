package com.fishsim.sim.world;

import com.fishsim.sim.config.BrainConfig;
import com.fishsim.sim.config.SimConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * SPEC.md §3.3/§11's determinism requirement extended to the Milestone 9 neural-brain paths —
 * genuinely new code (spatial queries for brain inputs, lazy brain creation, brain crossover/
 * mutation) that {@link WorldDeterminismTest} doesn't exercise, since its default config never
 * enables a brain mode.
 */
class WorldBrainDeterminismTest {

    private static final int TICKS = 500;

    @Test
    void neuralModeIsDeterministicForTheSameSeed() {
        assertSameSeedYieldsIdenticalHash(BrainConfig.Mode.NEURAL);
    }

    @Test
    void hybridModeIsDeterministicForTheSameSeed() {
        assertSameSeedYieldsIdenticalHash(BrainConfig.Mode.HYBRID);
    }

    private static void assertSameSeedYieldsIdenticalHash(BrainConfig.Mode mode) {
        SimConfig configA = new SimConfig();
        configA.brain.mode = mode;
        configA.fish.initialCount = 40; // small population keeps this test fast; determinism doesn't depend on scale
        SimConfig configB = new SimConfig();
        configB.brain.mode = mode;
        configB.fish.initialCount = 40;

        World a = new World(configA, 7L);
        World b = new World(configB, 7L);

        for (int i = 0; i < TICKS; i++) {
            a.step();
            b.step();
        }

        assertEquals(a.stateHash(), b.stateHash(), mode + " mode should be exactly as deterministic as steering mode");
    }
}
