package com.fishsim.sim.world;

import com.fishsim.sim.config.SimConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** SPEC.md §3.3 / §11: identical seed + config must yield identical state after N ticks. */
class WorldDeterminismTest {

    private static final int TICKS = 1000;

    @Test
    void sameSeedYieldsIdenticalStateHash() {
        World a = new World(new SimConfig(), 42L);
        World b = new World(new SimConfig(), 42L);

        for (int i = 0; i < TICKS; i++) {
            a.step();
            b.step();
        }

        assertEquals(TICKS, a.getTick());
        assertEquals(a.getTick(), b.getTick());
        assertEquals(a.stateHash(), b.stateHash());
    }

    @Test
    void differentSeedsYieldDifferentStateHash() {
        World a = new World(new SimConfig(), 1L);
        World b = new World(new SimConfig(), 2L);

        for (int i = 0; i < TICKS; i++) {
            a.step();
            b.step();
        }

        assertNotEquals(a.stateHash(), b.stateHash());
    }

    @Test
    void tickCountsUpOnePerStep() {
        World world = new World(new SimConfig(), 0L);
        assertEquals(0, world.getTick());
        world.step();
        assertEquals(1, world.getTick());
        world.step();
        assertEquals(2, world.getTick());
    }
}
