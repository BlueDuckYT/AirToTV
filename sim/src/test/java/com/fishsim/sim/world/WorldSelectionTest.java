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
 * Which genotype wins turns out to depend on *how* scarce food is, not just "scarce vs.
 * abundant" — see docs/DECISIONS.md for the full history of this test's tuning, including two
 * direction reversals. At the current tuning (severe scarcity), small bodies win: food is scarce
 * enough that a fish's per-tick eating-rate ceiling (which scales favorably with size,
 * mass^0.75) is no longer the bottleneck — there's rarely enough food sitting in a cell to hit
 * that ceiling regardless of mouth size — so a small body's strictly lower absolute maintenance
 * cost wins outright. Under milder scarcity this reverses (see docs/DECISIONS.md): once food is
 * abundant enough that a fish actually parks on cells faster than they regrow, the eating-rate
 * ceiling starts to matter again and large bodies win instead. The point of this test is that
 * the actual direction is measured here, not assumed, and that it's a strong, population-wide,
 * reproducible effect at this specific tuning — not that "small body wins" is a general law of
 * the simulation.
 */
class WorldSelectionTest {

    @Test
    void severeScarcityShiftsPopulationTowardSmallBodyGenotype() {
        SimConfig config = new SimConfig();
        config.worldWidth = 300;
        config.worldHeight = 300;
        config.algae.cellSize = 20;
        config.algae.maxEnergyPerCell = 0.25; // severely scarce — see docs/DECISIONS.md
        config.algae.growthRate = 0.005;
        config.algae.spreadRate = 0.05;
        config.algae.initialFillFraction = 0.5;
        config.fish.initialCount = 0; // replaced below with a hand-built mixed founder population
        // High enough that food scarcity, not this cap, is what actually limits the population -
        // otherwise everyone below the cap survives regardless of genotype and there's no
        // competitive pressure to measure.
        config.fish.maxPopulation = 3000;
        // Corpse return (Milestone 6) recycles energy from dead fish back into algae, which
        // partly refills the food supply from population turnover itself rather than only from
        // external growth — turned down (not off) so this test's actual subject (whether
        // scarcity in the *external* food supply selects for bodyLength) isn't diluted by how
        // strongly corpse recycling behaves.
        config.fish.corpseReturnFraction = 0.1;
        // Setting the founders' dietPosition to 0 isn't enough on its own — mutation could drift
        // it back above minCarnivoryToHunt over 40,000 ticks of reproduction. Push the threshold
        // out of dietPosition's reachable range ([0,1]) so predation (Milestone 6) can never
        // confound this bodyLength/scarcity measurement (Milestone 4), for the whole run.
        config.fish.minCarnivoryToHunt = 2.0;

        World world = new World(config, 123L);
        FishPopulation fish = world.getFish();

        GeneRegistry registry = GeneRegistry.STANDARD;
        float small = registry.get(GeneRegistry.BODY_LENGTH_INDEX).min;
        float large = registry.get(GeneRegistry.BODY_LENGTH_INDEX).max;
        double startingMeanBodyLength = (small + large) / 2.0;

        for (int i = 0; i < 80; i++) {
            float[] genes = registry.defaults();
            genes[GeneRegistry.BODY_LENGTH_INDEX] = (i % 2 == 0) ? small : large;
            // This test isolates bodyLength's plant-food/scarcity tradeoff (Milestone 4); the
            // registry default dietPosition (0.15) clears fish.minCarnivoryToHunt (0.1), which
            // would otherwise turn this into an unintended predation experiment (Milestone 6).
            genes[GeneRegistry.DIET_POSITION_INDEX] = 0f;
            // Likewise, force pure asexual reproduction (Milestone 7): crossover between the two
            // genotypes is already blocked by matingCompatibilityDistanceThreshold (bodyLength
            // alone puts them well above it), but mate-finding overhead and within-group
            // crossover are still an unrelated confound for a test whose subject is bodyLength
            // vs. scarcity, not reproduction mode.
            genes[GeneRegistry.SEXUAL_REPRODUCTION_TENDENCY_INDEX] = 0f;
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
        assertTrue(meanBodyLength < startingMeanBodyLength * 0.7,
            "expected the small-bodied genotype to dominate under severe scarcity: started at mean "
                + startingMeanBodyLength + " (50/50 mix), ended at " + meanBodyLength
                + " over " + fish.count() + " fish");
    }
}
