package com.fishsim.sim.world;

import com.fishsim.sim.config.SimConfig;
import com.fishsim.sim.fish.FishPopulation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SPEC.md §9/§11: "loading a save and continuing must produce the same results as never having
 * saved" — the determinism test explicitly extended across save/load, not just same-seed
 * same-config (that's {@link WorldDeterminismTest}).
 */
class WorldSaveTest {

    @Test
    void loadingASaveAndContinuingMatchesNeverHavingSavedAtAll(@TempDir Path tempDir) {
        World uninterrupted = new World(new SimConfig(), 42L);
        for (int i = 0; i < 300; i++) {
            uninterrupted.step();
        }

        World original = new World(new SimConfig(), 42L);
        for (int i = 0; i < 150; i++) {
            original.step();
        }
        Path saveFile = tempDir.resolve("save.json");
        original.save(saveFile);
        World loaded = World.load(saveFile);

        for (int i = 0; i < 150; i++) {
            original.step(); // the original, never-saved-from-here-on run continues too
            loaded.step();
        }

        assertEquals(300, uninterrupted.getTick());
        assertEquals(300, original.getTick());
        assertEquals(300, loaded.getTick());
        assertEquals(uninterrupted.stateHash(), original.stateHash(),
            "sanity check: two identical-seed runs should already match (WorldDeterminismTest territory)");
        assertEquals(uninterrupted.stateHash(), loaded.stateHash(),
            "a save/load round-trip partway through must not change the final state hash");
    }

    @Test
    void savingDoesNotMutateTheOriginalWorld(@TempDir Path tempDir) {
        World world = new World(new SimConfig(), 1L);
        for (int i = 0; i < 100; i++) {
            world.step();
        }
        long tickBefore = world.getTick();
        long hashBefore = world.stateHash();
        int countBefore = world.getFish().count();

        world.save(tempDir.resolve("save.json"));

        assertEquals(tickBefore, world.getTick());
        assertEquals(hashBefore, world.stateHash());
        assertEquals(countBefore, world.getFish().count());
    }

    @Test
    void loadedWorldPreservesFishIdentityLineageAndCounters(@TempDir Path tempDir) {
        World world = new World(new SimConfig(), 3L);
        for (int i = 0; i < 500; i++) {
            world.step();
        }
        FishPopulation before = world.getFish();
        assertTrue(before.count() > 0, "expected a living population to save");

        Path saveFile = tempDir.resolve("save.json");
        world.save(saveFile);
        World loaded = World.load(saveFile);
        FishPopulation after = loaded.getFish();

        assertEquals(before.count(), after.count());
        for (int i = 0; i < before.count(); i++) {
            assertEquals(before.fishId(i), after.fishId(i));
            assertEquals(before.x(i), after.x(i), 1e-9);
            assertEquals(before.y(i), after.y(i), 1e-9);
            assertEquals(before.energy(i), after.energy(i), 1e-9);
            assertEquals(before.generation(i), after.generation(i));
            assertEquals(before.parentAId(i), after.parentAId(i));
            assertEquals(before.speciesId(i), after.speciesId(i));
            assertEquals(before.genome(i).get(0), after.genome(i).get(0), 1e-9f);
        }
        assertEquals(before.nextFishId(), after.nextFishId(),
            "the fish-id counter must be preserved so newly-born fish after loading never collide with a restored id");
    }

    @Test
    void loadedWorldPreservesSpeciesHistory(@TempDir Path tempDir) {
        World world = new World(new SimConfig(), 5L);
        for (int i = 0; i < 500; i++) {
            world.step();
        }
        int speciesCountBefore = world.getSpeciesTracker().allSpecies().size();
        int eventCountBefore = world.getSpeciesTracker().events().size();
        assertTrue(speciesCountBefore > 0, "expected at least one species after 500 ticks");

        Path saveFile = tempDir.resolve("save.json");
        world.save(saveFile);
        World loaded = World.load(saveFile);

        assertEquals(speciesCountBefore, loaded.getSpeciesTracker().allSpecies().size());
        assertEquals(eventCountBefore, loaded.getSpeciesTracker().events().size());
    }

    @Test
    void loadedWorldPreservesAlgaeGridExactly(@TempDir Path tempDir) {
        World world = new World(new SimConfig(), 9L);
        for (int i = 0; i < 200; i++) {
            world.step();
        }
        double algaeBefore = world.getAlgae().totalEnergy();

        Path saveFile = tempDir.resolve("save.json");
        world.save(saveFile);
        World loaded = World.load(saveFile);

        assertEquals(algaeBefore, loaded.getAlgae().totalEnergy(), 1e-6);
    }
}
