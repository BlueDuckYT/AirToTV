package com.fishsim.sim.spatial;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.RepeatedTest;

import java.util.SplittableRandom;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** SPEC.md §11: spatial hash queries must return exactly the same results as brute force. */
class SpatialHashTest {

    private static final double WORLD_SIZE = 500.0;
    private static final int ENTITY_COUNT = 300;

    @RepeatedTest(20)
    void matchesBruteForceOnRandomData() {
        SplittableRandom random = new SplittableRandom(1234);
        double[] xs = new double[ENTITY_COUNT];
        double[] ys = new double[ENTITY_COUNT];
        SpatialHash hash = new SpatialHash(WORLD_SIZE, WORLD_SIZE, 25.0);

        for (int i = 0; i < ENTITY_COUNT; i++) {
            xs[i] = random.nextDouble(0, WORLD_SIZE);
            ys[i] = random.nextDouble(0, WORLD_SIZE);
            hash.insert(i, xs[i], ys[i]);
        }

        for (int trial = 0; trial < 10; trial++) {
            double qx = random.nextDouble(0, WORLD_SIZE);
            double qy = random.nextDouble(0, WORLD_SIZE);
            double radius = random.nextDouble(1, 80);

            TreeSet<Integer> expected = bruteForce(xs, ys, qx, qy, radius);

            IntList actualList = new IntList();
            hash.queryRadius(qx, qy, radius, xs, ys, actualList);
            TreeSet<Integer> actual = new TreeSet<>();
            for (int i = 0; i < actualList.size(); i++) {
                actual.add(actualList.get(i));
            }

            assertEquals(expected, actual,
                "mismatch for query (" + qx + "," + qy + ") r=" + radius);
        }
    }

    @Test
    void emptyHashReturnsNoResults() {
        SpatialHash hash = new SpatialHash(WORLD_SIZE, WORLD_SIZE, 25.0);
        IntList out = new IntList();
        hash.queryRadius(10, 10, 100, new double[0], new double[0], out);
        assertEquals(0, out.size());
    }

    @Test
    void findsExactSelfAtZeroRadius() {
        double[] xs = {42.0};
        double[] ys = {42.0};
        SpatialHash hash = new SpatialHash(WORLD_SIZE, WORLD_SIZE, 25.0);
        hash.insert(0, xs[0], ys[0]);

        IntList out = new IntList();
        hash.queryRadius(42.0, 42.0, 0.0, xs, ys, out);

        assertEquals(1, out.size());
        assertEquals(0, out.get(0));
    }

    private static TreeSet<Integer> bruteForce(double[] xs, double[] ys, double qx, double qy, double radius) {
        TreeSet<Integer> result = new TreeSet<>();
        double r2 = radius * radius;
        for (int i = 0; i < xs.length; i++) {
            double dx = xs[i] - qx;
            double dy = ys[i] - qy;
            if (dx * dx + dy * dy <= r2) {
                result.add(i);
            }
        }
        return result;
    }
}
