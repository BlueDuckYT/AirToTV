package com.fishsim.sim.profiling;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SPEC.md §10: "a lightweight profiler overlay showing time spent in sensing, behavior, physics, ecology, speciation, and rendering." */
class TickProfilerTest {

    @Test
    void lastNanosReflectsTheMostRecentRecording() {
        TickProfiler profiler = new TickProfiler();
        profiler.record(Phase.ECOLOGY, 1000);
        assertEquals(1000, profiler.lastNanos(Phase.ECOLOGY));
        profiler.record(Phase.ECOLOGY, 2000);
        assertEquals(2000, profiler.lastNanos(Phase.ECOLOGY));
    }

    @Test
    void phasesAreIndependent() {
        TickProfiler profiler = new TickProfiler();
        profiler.record(Phase.ECOLOGY, 500);
        profiler.record(Phase.SPECIATION, 700);
        assertEquals(500, profiler.lastNanos(Phase.ECOLOGY));
        assertEquals(700, profiler.lastNanos(Phase.SPECIATION));
        assertEquals(0, profiler.lastNanos(Phase.FISH_MOVEMENT), "an untouched phase should report zero, not garbage");
    }

    @Test
    void averageConvergesTowardARepeatedValue() {
        TickProfiler profiler = new TickProfiler();
        for (int i = 0; i < 200; i++) {
            profiler.record(Phase.FISH_MOVEMENT, 1_000_000); // 1ms every tick
        }
        assertEquals(1.0, profiler.averageMillis(Phase.FISH_MOVEMENT), 0.01,
            "after many identical samples, the smoothed average should converge to that value");
    }

    @Test
    void averageRespondsToASuddenChangeGradually() {
        TickProfiler profiler = new TickProfiler();
        for (int i = 0; i < 50; i++) {
            profiler.record(Phase.PREDATION, 1000);
        }
        profiler.record(Phase.PREDATION, 100_000); // a sudden spike
        assertTrue(profiler.averageNanos(Phase.PREDATION) < 100_000,
            "one spike shouldn't immediately jump the smoothed average all the way to it");
        assertTrue(profiler.averageNanos(Phase.PREDATION) > 1000,
            "but it should still pull the average up from the steady-state value");
    }
}
