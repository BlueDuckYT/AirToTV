package com.fishsim.sim.fish;

import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.Genome;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FishPopulationTest {

    private static Genome genomeWithMass(double mass) {
        float[] values = GeneRegistry.STANDARD.defaults();
        values[GeneRegistry.BODY_LENGTH_INDEX] = (float) mass;
        return new Genome(values);
    }

    @Test
    void spawnStoresGivenFields() {
        FishPopulation fish = new FishPopulation(4);
        int i = fish.spawn(10, 20, 5.0, genomeWithMass(2.0));

        assertEquals(1, fish.count());
        assertEquals(10, fish.x(i));
        assertEquals(20, fish.y(i));
        assertEquals(5.0, fish.energy(i));
        assertEquals(2.0, fish.mass(i));
        assertEquals(0, fish.age(i));
        assertEquals(0, fish.vx(i));
        assertEquals(0, fish.vy(i));
    }

    @Test
    void removeSwapsLastFishIntoRemovedSlot() {
        FishPopulation fish = new FishPopulation(4);
        int a = fish.spawn(1, 1, 1, genomeWithMass(1));
        int b = fish.spawn(2, 2, 2, genomeWithMass(1));
        int c = fish.spawn(3, 3, 3, genomeWithMass(1));
        assertEquals(3, fish.count());

        fish.remove(a); // removes index 0; index 2 (c) should move into slot 0

        assertEquals(2, fish.count());
        assertEquals(3, fish.x(0)); // c's data now at slot 0
        assertEquals(2, fish.x(1)); // b untouched at slot 1
    }

    @Test
    void removingLastElementJustShrinksCount() {
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(1, 1, 1, genomeWithMass(1));
        int b = fish.spawn(2, 2, 2, genomeWithMass(1));

        fish.remove(b);

        assertEquals(1, fish.count());
        assertEquals(1, fish.x(0));
    }

    @Test
    void capacityGrowsBeyondInitialAllocation() {
        FishPopulation fish = new FishPopulation(2);
        for (int i = 0; i < 20; i++) {
            fish.spawn(i, i, 1.0, genomeWithMass(1));
        }

        assertEquals(20, fish.count());
        for (int i = 0; i < 20; i++) {
            assertEquals(i, fish.x(i));
        }
    }

    @Test
    void totalEnergySumsOnlyAliveFish() {
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(0, 0, 3.0, genomeWithMass(1));
        int b = fish.spawn(0, 0, 4.0, genomeWithMass(1));
        fish.spawn(0, 0, 5.0, genomeWithMass(1));

        assertEquals(12.0, fish.totalEnergy(), 1e-9);

        fish.remove(b);
        assertEquals(8.0, fish.totalEnergy(), 1e-9);
    }
}
