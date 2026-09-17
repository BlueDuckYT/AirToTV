package com.fishsim.sim.fish;

import com.fishsim.sim.config.AlgaeConfig;
import com.fishsim.sim.config.BrainConfig;
import com.fishsim.sim.config.EnvironmentConfig;
import com.fishsim.sim.config.FishConfig;
import com.fishsim.sim.config.GeneticsConfig;
import com.fishsim.sim.ecology.AlgaeGrid;
import com.fishsim.sim.environment.BarrierSet;
import com.fishsim.sim.environment.Biome;
import com.fishsim.sim.environment.BiomeMap;
import com.fishsim.sim.environment.Environment;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.Genome;
import com.fishsim.sim.rng.Rng;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** SPEC.md §5.3 Behavior: "Flee distance — how early to flee," Milestone 14. */
class FishSystemFleeTest {

    private static final double WORLD_SIZE = 300.0;

    private static Environment neutralEnvironment() {
        EnvironmentConfig envConfig = new EnvironmentConfig();
        Biome biome = new Biome(envConfig.biomes.get(0));
        BiomeMap map = BiomeMap.uniform(biome, WORLD_SIZE, WORLD_SIZE);
        return new Environment(map, new BarrierSet(envConfig.barriers), envConfig);
    }

    private static AlgaeConfig noFoodAlgaeConfig() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0;
        algaeConfig.growthRate = 0;
        algaeConfig.spreadRate = 0;
        return algaeConfig;
    }

    @Test
    void fishWithFleeDistanceSwimsAwayFromANearbyPredator() {
        AlgaeConfig algaeConfig = noFoodAlgaeConfig();
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] preyGenes = GeneRegistry.STANDARD.defaults();
        preyGenes[GeneRegistry.FLEE_DISTANCE_INDEX] = 100f;
        preyGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 0f; // can't itself be mistaken for a threat

        float[] predatorGenes = GeneRegistry.STANDARD.defaults();
        predatorGenes[GeneRegistry.DIET_POSITION_INDEX] = 1f; // obligate carnivore
        predatorGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 1.5f; // easily big enough to eat the prey
        predatorGenes[GeneRegistry.FLEE_DISTANCE_INDEX] = 0f; // doesn't itself flee — stays put-ish

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(150, 150, 20.0, new Genome(preyGenes)); // index 0: prey
        fish.spawn(170, 150, 200.0, new Genome(predatorGenes)); // index 1: predator, 20 units away, much bigger

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        double startX = fish.x(0);
        for (int t = 0; t < 10 && fish.count() > 0; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, t);
        }

        assertTrue(fish.count() >= 1, "the prey fish shouldn't have already been eaten in just 10 ticks at this starting distance");
        assertTrue(fish.x(0) < startX - 1.0,
            "a fish with fleeDistance=100 should swim away (decreasing x) from a predator 20 units to its right: "
                + "startX=" + startX + " finalX=" + fish.x(0));
    }

    @Test
    void fleeingSkipsFoodSeekingThatTick() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.growthRate = 0;
        algaeConfig.spreadRate = 0;
        algaeConfig.initialFillFraction = 0;
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        // Threat directly on the +x side (flee pulls -x, not -y/+y at all); food directly on the
        // -y side (food-seeking, if it ran, would pull +y... more precisely toward smaller y). The
        // two pulls are orthogonal, so which one actually fired is unambiguous from y alone: if
        // food-seeking still ran despite the threat, y would move noticeably; if flee correctly
        // suppressed it, y barely moves (separation from the threat is pure +x/-x here too, since
        // the threat sits at the same y as the prey).
        algae.add(algae.cellX(150), algae.cellY(110), algaeConfig.maxEnergyPerCell, algaeConfig.maxEnergyPerCell);

        Environment environment = neutralEnvironment();
        FishConfig fishConfig = new FishConfig();
        fishConfig.wanderWeight = 0;
        fishConfig.movementCostCoefficient = 0;
        fishConfig.senseRadius = 60.0; // food 40 units away is well within range
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] preyGenes = GeneRegistry.STANDARD.defaults();
        preyGenes[GeneRegistry.FLEE_DISTANCE_INDEX] = 100f;
        preyGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 0f;

        float[] predatorGenes = GeneRegistry.STANDARD.defaults();
        predatorGenes[GeneRegistry.DIET_POSITION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 1.5f;
        predatorGenes[GeneRegistry.FLEE_DISTANCE_INDEX] = 0f;

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(150, 150, 20.0, new Genome(preyGenes)); // index 0: prey; food is 40 units in -y
        fish.spawn(170, 150, 200.0, new Genome(predatorGenes)); // index 1: predator, same y, 20 units in +x

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, 0);

        // A single tick's position delta from a standing start is quadratically tiny (accel -> dt
        // -> velocity -> dt -> position), so check velocity direction rather than position magnitude.
        assertTrue(fish.vx(0) < -0.1, "the prey should be accelerating away (negative vx) from the +x threat: vx=" + fish.vx(0));
        // Not an exact 0: the predator (fleeDistance=0, so it runs its own unrelated food-seeking
        // toward the same food cell) is processed first in this tick's backward iteration and picks
        // up a tiny bit of its own y-velocity before the prey's turn — and separation/threat queries
        // read fish positions live, not from the top-of-tick snapshot (see rebuildSpatialHash's
        // callers' comments), so a sliver of that leaks into the prey's threat vector too. 0.5 is
        // comfortably below what the prey's OWN food-seeking would have produced (~1.6+) had flee
        // failed to suppress it, so this still clearly distinguishes the two.
        assertTrue(Math.abs(fish.vy(0)) < 0.5,
            "fleeing should have skipped seeking the -y food entirely this tick, so vy shouldn't have moved "
                + "toward it: vy=" + fish.vy(0));
    }
}
