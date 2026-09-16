package com.fishsim.sim.world;

import com.fishsim.sim.config.SimConfig;
import com.fishsim.sim.fish.FishPopulation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SPEC.md §7.4: "snapshot/restore so an interesting moment can be replayed." */
class WorldSnapshotTest {

    @Test
    void restoreRecreatesFishCountEnergyAndPositions() {
        World world = new World(new SimConfig(), 7L);
        for (int i = 0; i < 500; i++) {
            world.step();
        }
        FishPopulation before = world.getFish();
        int countBefore = before.count();
        assertTrue(countBefore > 0, "expected a living population to snapshot");
        double[] xsBefore = new double[countBefore];
        double[] energyBefore = new double[countBefore];
        for (int i = 0; i < countBefore; i++) {
            xsBefore[i] = before.x(i);
            energyBefore[i] = before.energy(i);
        }

        WorldSnapshot snapshot = world.snapshot();

        for (int i = 0; i < 500; i++) {
            world.step(); // population/positions/energy all change further
        }
        assertTrue(world.getFish().count() != countBefore || world.getFish().x(0) != xsBefore[0],
            "sanity check: the world should have actually changed before restoring");

        world.restoreSnapshot(snapshot);

        FishPopulation after = world.getFish();
        assertEquals(countBefore, after.count(), "restored population size should match the snapshot");
        for (int i = 0; i < countBefore; i++) {
            assertEquals(xsBefore[i], after.x(i), 1e-9, "restored fish position should match the snapshot");
            assertEquals(energyBefore[i], after.energy(i), 1e-9, "restored fish energy should match the snapshot");
        }
    }

    @Test
    void restoreResetsTheTickCounter() {
        World world = new World(new SimConfig(), 1L);
        for (int i = 0; i < 200; i++) {
            world.step();
        }
        WorldSnapshot snapshot = world.snapshot();
        assertEquals(200, world.getTick());

        for (int i = 0; i < 300; i++) {
            world.step();
        }
        assertEquals(500, world.getTick());

        world.restoreSnapshot(snapshot);
        assertEquals(200, world.getTick(), "restoring should roll the tick counter back to the snapshot's tick");
    }

    @Test
    void restoreRecreatesAlgaeEnergyExactly() {
        World world = new World(new SimConfig(), 3L);
        for (int i = 0; i < 300; i++) {
            world.step();
        }
        double algaeBefore = world.getAlgae().totalEnergy();
        WorldSnapshot snapshot = world.snapshot();

        for (int i = 0; i < 300; i++) {
            world.step();
        }

        world.restoreSnapshot(snapshot);
        assertEquals(algaeBefore, world.getAlgae().totalEnergy(), 1e-6,
            "restored algae grid total energy should match the snapshot exactly");
    }
}
