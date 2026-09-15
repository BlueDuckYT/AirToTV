package com.fishsim.sim.world;

import com.fishsim.sim.config.SimConfig;
import com.fishsim.sim.fish.FishPopulation;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.Genome;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SPEC.md §12 Milestone 4: "Verify selection actually changes gene averages over time." Every
 * gene expressed by {@code FishSystem} now carries both a cost and a benefit (Milestone 4,
 * docs/DECISIONS.md), so there's no hardcoded "obviously correct" direction — this test measures
 * whichever direction actually wins, empirically, by letting a 50/50 mix of a small-bodied and a
 * large-bodied genotype compete under scarcity through the same reproduction/death mechanics
 * driving everything else in the sim.
 *
 * It turns out large bodies win here, which was not the original prediction (a first version of
 * this test assumed small would win, on the theory that scarcity should suppress the value of a
 * higher eating-rate ceiling). What actually happens: food regrows far slower than *either*
 * genotype can eat it once parked on a cell (a max cell drains in ~30-120 ticks depending on
 * mass, vs. a much slower regrowth rate), so the eating-rate ceiling — which scales with
 * mass^0.75, same as metabolic cost — binds for both genotypes even under global scarcity. A
 * bigger mouth's absolute intake advantage then dominates its absolute cost disadvantage. See
 * docs/DECISIONS.md for the full writeup; the point of this test is that the direction is
 * measured, not assumed, and that it's a strong, population-wide, reproducible effect rather
 * than noise.
 */
class WorldSelectionTest {

    @Test
    void scarcityShiftsPopulationTowardLargeBodyGenotype() {
        SimConfig config = new SimConfig();
        config.worldWidth = 300;
        config.worldHeight = 300;
        config.algae.cellSize = 20;
        config.algae.maxEnergyPerCell = 2.0; // scarce
        config.algae.growthRate = 0.04;
        config.algae.spreadRate = 0.05;
        config.algae.initialFillFraction = 0.5;
        config.fish.initialCount = 0; // replaced below with a hand-built mixed founder population
        // High enough that food scarcity, not this cap, is what actually limits the population -
        // otherwise everyone below the cap survives regardless of genotype and there's no
        // competitive pressure to measure.
        config.fish.maxPopulation = 3000;

        World world = new World(config, 123L);
        FishPopulation fish = world.getFish();

        GeneRegistry registry = GeneRegistry.STANDARD;
        float small = registry.get(GeneRegistry.BODY_LENGTH_INDEX).min;
        float large = registry.get(GeneRegistry.BODY_LENGTH_INDEX).max;
        double startingMeanBodyLength = (small + large) / 2.0;

        for (int i = 0; i < 80; i++) {
            float[] genes = registry.defaults();
            genes[GeneRegistry.BODY_LENGTH_INDEX] = (i % 2 == 0) ? small : large;
            double x = world.getRng().nextDouble(0, config.worldWidth);
            double y = world.getRng().nextDouble(0, config.worldHeight);
            fish.spawn(x, y, config.fish.startingEnergy, new Genome(genes));
        }

        // Enough ticks for many generations of turnover under scarcity; small world/population
        // keeps this fast despite the tick count.
        for (int t = 0; t < 40_000; t++) {
            world.step();
            if (fish.count() == 0) {
                break; // extinction is a valid outcome under harsh enough scarcity; nothing left to measure
            }
        }

        assertTrue(fish.count() > 0, "population went extinct; can't measure selection (tune the scenario)");
        assertTrue(fish.count() < config.fish.maxPopulation,
            "population hit the artificial cap rather than being food-limited; scarcity wasn't "
                + "actually the binding constraint (tune the scenario)");

        double meanBodyLength = 0;
        for (int i = 0; i < fish.count(); i++) {
            meanBodyLength += fish.genome(i).get(GeneRegistry.BODY_LENGTH_INDEX);
        }
        meanBodyLength /= fish.count();

        // A shift across the whole surviving population (not just a couple of outliers) is what
        // distinguishes selection from genetic drift here.
        assertTrue(meanBodyLength > startingMeanBodyLength * 1.15,
            "expected the large-bodied genotype to dominate: started at mean "
                + startingMeanBodyLength + " (50/50 mix), ended at " + meanBodyLength
                + " over " + fish.count() + " fish");
    }
}
