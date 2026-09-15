package com.fishsim.sim.time;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FixedTimestepAccumulatorTest {

    @Test
    void exactFrameProducesExactSteps() {
        // tickRate 30 => tickSeconds = 1/30. A 1 second frame at 1x should yield 30 ticks.
        FixedTimestepAccumulator acc = new FixedTimestepAccumulator(30.0, 1000);
        assertEquals(30, acc.accumulate(1.0, 1.0));
    }

    @Test
    void leftoverTimeCarriesOverToNextFrame() {
        FixedTimestepAccumulator acc = new FixedTimestepAccumulator(30.0, 1000);
        // 10 frames of 1/60s (half a tick each) at 1x should total 5 ticks, arriving in pairs.
        int total = 0;
        for (int i = 0; i < 10; i++) {
            total += acc.accumulate(1.0 / 60.0, 1.0);
        }
        assertEquals(5, total);
    }

    @Test
    void pausedProducesNoSteps() {
        FixedTimestepAccumulator acc = new FixedTimestepAccumulator(30.0, 1000);
        assertEquals(0, acc.accumulate(5.0, 0.0));
    }

    @Test
    void speedMultiplierScalesSteps() {
        FixedTimestepAccumulator acc = new FixedTimestepAccumulator(30.0, 1000);
        // 1 real second at 10x should behave like 10 simulated seconds => 300 ticks.
        assertEquals(300, acc.accumulate(1.0, 10.0));
    }

    @Test
    void hugeFrameIsCappedAndDoesNotBacklog() {
        FixedTimestepAccumulator acc = new FixedTimestepAccumulator(30.0, 10);
        // A 100 second stall (e.g. a debugger pause) would be 3000 ticks; capped to 10, and the
        // dropped backlog must not reappear on the next, ordinary frame.
        assertEquals(10, acc.accumulate(100.0, 1.0));
        assertEquals(0, acc.accumulate(0.0, 1.0));
    }

    @Test
    void resetClearsAccumulator() {
        FixedTimestepAccumulator acc = new FixedTimestepAccumulator(30.0, 1000);
        acc.accumulate(1.0 / 60.0, 1.0); // half a tick banked
        acc.reset();
        assertEquals(0, acc.accumulate(1.0 / 60.0, 1.0)); // would have been 1 without the reset
    }
}
