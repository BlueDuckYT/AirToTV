package com.fishsim.sim.spatial;

import java.util.Arrays;

/**
 * Growable {@code int} array, used where a bucket of entity indices is needed without the
 * boxing/allocation overhead of {@code ArrayList<Integer>} (SPEC.md §10: avoid per-tick
 * allocations, prefer primitive arrays over boxed collections).
 */
public final class IntList {

    private int[] data;
    private int size;

    public IntList() {
        this(16);
    }

    public IntList(int initialCapacity) {
        data = new int[Math.max(1, initialCapacity)];
    }

    public void add(int value) {
        if (size == data.length) {
            data = Arrays.copyOf(data, data.length * 2);
        }
        data[size++] = value;
    }

    public int get(int index) {
        if (index < 0 || index >= size) {
            throw new IndexOutOfBoundsException("index " + index + " size " + size);
        }
        return data[index];
    }

    public int size() {
        return size;
    }

    /** Resets the logical size to zero without shrinking the backing array. */
    public void clear() {
        size = 0;
    }
}
