package com.fishsim.sim.rng;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RngTest {

    @Test
    void sameSeedProducesSameSequence() {
        Rng a = new Rng(42);
        Rng b = new Rng(42);
        for (int i = 0; i < 100; i++) {
            assertEquals(a.nextLong(), b.nextLong());
            assertEquals(a.nextDouble(), b.nextDouble());
            assertEquals(a.nextGaussian(), b.nextGaussian());
        }
    }

    @Test
    void differentSeedsDiverge() {
        Rng a = new Rng(1);
        Rng b = new Rng(2);
        boolean anyDifferent = false;
        for (int i = 0; i < 20; i++) {
            if (a.nextLong() != b.nextLong()) {
                anyDifferent = true;
                break;
            }
        }
        assertTrue(anyDifferent);
    }

    @Test
    void splitStreamsAreIndependentButDeterministic() {
        Rng a1 = new Rng(7);
        Rng a2 = new Rng(7);

        Rng childA = a1.split();
        long parentDraw = a1.nextLong();
        long childDraw = childA.nextLong();

        Rng childB = a2.split();
        long parentDraw2 = a2.nextLong();
        long childDraw2 = childB.nextLong();

        assertEquals(parentDraw, parentDraw2);
        assertEquals(childDraw, childDraw2);
        assertNotEquals(parentDraw, childDraw);
    }

    @Test
    void nextDoubleIsWithinUnitRange() {
        Rng rng = new Rng(123);
        for (int i = 0; i < 1000; i++) {
            double v = rng.nextDouble();
            assertTrue(v >= 0.0 && v < 1.0, "nextDouble() out of range: " + v);
        }
    }

    @Test
    void nextIntRespectsBound() {
        Rng rng = new Rng(99);
        for (int i = 0; i < 1000; i++) {
            int v = rng.nextInt(10);
            assertTrue(v >= 0 && v < 10, "nextInt(10) out of range: " + v);
        }
    }

    /** SPEC.md §9: save/load must persist RNG state so a resumed run continues identically. */
    @Test
    void capturedStateRestoresTheExactSameFutureSequence() {
        Rng original = new Rng(1234);
        for (int i = 0; i < 50; i++) {
            original.nextDouble(); // advance partway through the stream first
        }

        Rng.RngState captured = original.captureState();
        Rng restored = Rng.fromState(captured);

        for (int i = 0; i < 200; i++) {
            assertEquals(original.nextLong(), restored.nextLong());
            assertEquals(original.nextDouble(), restored.nextDouble());
            assertEquals(original.nextGaussian(), restored.nextGaussian());
        }
    }

    /** A save/load boundary landing between a Box-Muller pair must not lose the cached spare value. */
    @Test
    void capturedStateRestoresAPendingSpareGaussianExactly() {
        Rng original = new Rng(55);
        double firstOfPair = original.nextGaussian(); // consumes two doubles, caches a spare

        Rng.RngState captured = original.captureState();
        Rng restored = Rng.fromState(captured);

        assertEquals(original.nextGaussian(), restored.nextGaussian(), "the cached spare should survive a save/load round-trip");
    }
}
