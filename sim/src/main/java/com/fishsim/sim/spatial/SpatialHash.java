package com.fishsim.sim.spatial;

/**
 * Uniform grid spatial index over a fixed-size world (SPEC.md §4.4). Cell size should be
 * roughly the typical sensing range of whatever's being queried. Rebuilt from scratch each tick
 * via {@link #clear()} + {@link #insert}; the bucket arrays themselves are reused across ticks
 * (just their logical size is reset), so a full rebuild allocates nothing.
 *
 * Entities are referred to by caller-assigned {@code int} ids (typically an index into a
 * struct-of-arrays population). Position lookup for exact-distance filtering is the caller's
 * responsibility (via the {@code xs}/{@code ys} arrays passed to {@link #queryRadius}) rather
 * than something this class stores itself, so the same hash implementation works for fish,
 * food, or anything else with positions in parallel arrays.
 */
public final class SpatialHash {

    private final double cellSize;
    private final int gridWidth;
    private final int gridHeight;
    private final IntList[] buckets;

    public SpatialHash(double worldWidth, double worldHeight, double cellSize) {
        if (cellSize <= 0) {
            throw new IllegalArgumentException("cellSize must be positive, was " + cellSize);
        }
        this.cellSize = cellSize;
        this.gridWidth = Math.max(1, (int) Math.ceil(worldWidth / cellSize));
        this.gridHeight = Math.max(1, (int) Math.ceil(worldHeight / cellSize));
        this.buckets = new IntList[gridWidth * gridHeight];
        for (int i = 0; i < buckets.length; i++) {
            buckets[i] = new IntList();
        }
    }

    public void clear() {
        for (IntList bucket : buckets) {
            bucket.clear();
        }
    }

    public void insert(int id, double x, double y) {
        buckets[cellIndex(x, y)].add(id);
    }

    /**
     * Finds every inserted id within {@code radius} of ({@code x}, {@code y}), filtered to
     * exact circular distance (not just the overlapping cells), and appends them to
     * {@code out} (which is NOT cleared first, so callers can accumulate or reuse a buffer at
     * their discretion).
     *
     * @param xs positions of inserted ids, indexed by id (same arrays the caller inserted from)
     * @param ys positions of inserted ids, indexed by id
     */
    public void queryRadius(double x, double y, double radius, double[] xs, double[] ys, IntList out) {
        int minCx = clampX((int) Math.floor((x - radius) / cellSize));
        int maxCx = clampX((int) Math.floor((x + radius) / cellSize));
        int minCy = clampY((int) Math.floor((y - radius) / cellSize));
        int maxCy = clampY((int) Math.floor((y + radius) / cellSize));
        double r2 = radius * radius;

        for (int cy = minCy; cy <= maxCy; cy++) {
            int rowBase = cy * gridWidth;
            for (int cx = minCx; cx <= maxCx; cx++) {
                IntList bucket = buckets[rowBase + cx];
                for (int i = 0; i < bucket.size(); i++) {
                    int id = bucket.get(i);
                    double dx = xs[id] - x;
                    double dy = ys[id] - y;
                    if (dx * dx + dy * dy <= r2) {
                        out.add(id);
                    }
                }
            }
        }
    }

    private int cellIndex(double x, double y) {
        int cx = clampX((int) Math.floor(x / cellSize));
        int cy = clampY((int) Math.floor(y / cellSize));
        return cy * gridWidth + cx;
    }

    private int clampX(int cx) {
        return Math.min(Math.max(cx, 0), gridWidth - 1);
    }

    private int clampY(int cy) {
        return Math.min(Math.max(cy, 0), gridHeight - 1);
    }
}
