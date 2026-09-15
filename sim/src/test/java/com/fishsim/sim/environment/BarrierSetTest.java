package com.fishsim.sim.environment;

import com.fishsim.sim.config.BarrierSpec;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BarrierSetTest {

    private static BarrierSpec wall(String id, double minX, double minY, double maxX, double maxY) {
        BarrierSpec spec = new BarrierSpec();
        spec.id = id;
        spec.minX = minX;
        spec.minY = minY;
        spec.maxX = maxX;
        spec.maxY = maxY;
        return spec;
    }

    @Test
    void blocksPointsInsideAnActiveBarrier() {
        BarrierSet barriers = new BarrierSet(List.of(wall("wall", 10, 10, 20, 20)));

        assertTrue(barriers.blocks(15, 15));
        assertFalse(barriers.blocks(5, 5));
        assertFalse(barriers.blocks(25, 25));
    }

    @Test
    void boundaryIsInclusive() {
        BarrierSet barriers = new BarrierSet(List.of(wall("wall", 10, 10, 20, 20)));

        assertTrue(barriers.blocks(10, 10));
        assertTrue(barriers.blocks(20, 20));
    }

    @Test
    void toggleDeactivatesAndReactivates() {
        BarrierSet barriers = new BarrierSet(List.of(wall("wall", 10, 10, 20, 20)));
        assertTrue(barriers.blocks(15, 15));

        barriers.setActive("wall", false);
        assertFalse(barriers.blocks(15, 15), "deactivated barrier should not block");

        barriers.setActive("wall", true);
        assertTrue(barriers.blocks(15, 15), "reactivated barrier should block again");
    }

    @Test
    void gapBetweenTwoRectanglesIsPassable() {
        // A wall along x=[10,20] for y=[0,40], but split into two segments leaving a gap at y=[15,25].
        BarrierSet barriers = new BarrierSet(List.of(
            wall("north", 10, 0, 20, 15),
            wall("south", 10, 25, 20, 40)));

        assertTrue(barriers.blocks(15, 5));
        assertTrue(barriers.blocks(15, 35));
        assertFalse(barriers.blocks(15, 20), "should be able to pass through the gap");
    }

    @Test
    void togglingUnknownIdThrows() {
        BarrierSet barriers = new BarrierSet(List.of(wall("wall", 0, 0, 1, 1)));
        assertThrows(IllegalArgumentException.class, () -> barriers.setActive("nonexistent", false));
    }
}
