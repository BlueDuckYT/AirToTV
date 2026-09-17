package com.fishsim.sim.fish;

import com.fishsim.sim.brain.NeuralBrain;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SPEC.md §4.6 Stage 2: choosing steering/neural/hybrid actually changes fish behavior. */
class FishSystemBrainTest {

    private static final double WORLD_SIZE = 200.0;

    private static Environment neutralEnvironment() {
        EnvironmentConfig envConfig = new EnvironmentConfig();
        Biome biome = new Biome(envConfig.biomes.get(0));
        BiomeMap map = BiomeMap.uniform(biome, WORLD_SIZE, WORLD_SIZE);
        return new Environment(map, new BarrierSet(envConfig.barriers), envConfig);
    }

    /** All weights zero except the given output biases, each driven hard enough for tanh to saturate — every other output stays ~0 regardless of input. */
    private static NeuralBrain multiOutputBrain(int hiddenCount, int[] outputIndices, float[] signs) {
        float[] weights = new float[NeuralBrain.weightCount(hiddenCount)];
        int outputBiasOffset = NeuralBrain.INPUT_COUNT * hiddenCount + hiddenCount + hiddenCount * NeuralBrain.OUTPUT_COUNT;
        for (int k = 0; k < outputIndices.length; k++) {
            weights[outputBiasOffset + outputIndices[k]] = signs[k] * 10f;
        }
        return new NeuralBrain(hiddenCount, weights);
    }

    private static NeuralBrain constantOutputBrain(int hiddenCount, int outputIndex, float sign) {
        return multiOutputBrain(hiddenCount, new int[]{outputIndex}, new float[]{sign});
    }

    /** Thrust output driven to -1 (tanh saturates), so thrust01 = (tanh(-10)+1)*0.5 ≈ 0 — a fish with this brain doesn't move under its own power in NEURAL mode, regardless of turn. */
    private static NeuralBrain stationaryBrain(int hiddenCount) {
        return constantOutputBrain(hiddenCount, 1, -1f);
    }

    @Test
    void neuralModeWithDifferentBrainsProducesDifferentTrajectories() {
        FishConfig fishConfig = new FishConfig();
        fishConfig.maxAgeTicks = 1_000_000;
        fishConfig.wanderJitter = 0; // isolate the brain's own steering choice from wander-heading noise
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.growthRate = 0;
        Environment environment = neutralEnvironment();
        GeneticsConfig geneticsConfig = new GeneticsConfig();
        BrainConfig brainConfig = new BrainConfig();
        brainConfig.mode = BrainConfig.Mode.NEURAL;

        // Turn hard left vs. turn hard right; both fish start identically otherwise.
        double finalXLeft = runNeuralFish(fishConfig, algaeConfig, environment, geneticsConfig, brainConfig,
            constantOutputBrain(brainConfig.hiddenLayerSize, 0, -1f));
        double finalXRight = runNeuralFish(fishConfig, algaeConfig, environment, geneticsConfig, brainConfig,
            constantOutputBrain(brainConfig.hiddenLayerSize, 0, 1f));

        assertNotEquals(finalXLeft, finalXRight, "different brain weights should steer the fish differently");
    }

    private static double runNeuralFish(FishConfig fishConfig, AlgaeConfig algaeConfig, Environment environment,
                                         GeneticsConfig geneticsConfig, BrainConfig brainConfig, NeuralBrain brain) {
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        FishPopulation fish = new FishPopulation(4);
        int i = fish.spawn(100, 100, 20.0, Genome.defaults(GeneRegistry.STANDARD));
        fish.setBrain(i, brain);
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < 60; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, brainConfig, rng, 1.0 / 30.0, t);
        }
        return fish.x(0);
    }

    @Test
    void attackGateBlocksAnOtherwiseCertainKillWhenTheBrainSaysNo() {
        BrainConfig brainConfig = new BrainConfig();
        brainConfig.mode = BrainConfig.Mode.NEURAL;

        int survivorsWhenBlocked = runAttackScenario(brainConfig, constantOutputBrain(brainConfig.hiddenLayerSize, 2, -1f));
        int survivorsWhenAllowed = runAttackScenario(brainConfig, constantOutputBrain(brainConfig.hiddenLayerSize, 2, 1f));

        assertEquals(2, survivorsWhenBlocked, "a brain that outputs a negative attack signal should never attempt the hunt");
        assertEquals(1, survivorsWhenAllowed, "a brain that outputs a positive attack signal should hunt exactly like steering mode would");
    }

    private static int runAttackScenario(BrainConfig brainConfig, NeuralBrain predatorBrain) {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0;
        algaeConfig.growthRate = 0;
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();

        FishConfig fishConfig = new FishConfig();
        fishConfig.maxAgeTicks = 1_000_000;
        fishConfig.baseDetectionChance = 1.0;
        fishConfig.contrastDetectionWeight = 0;
        fishConfig.preferenceDetectionWeight = 0;
        fishConfig.baseCatchChance = 1.0;
        fishConfig.jawStrengthCatchWeight = 0;
        fishConfig.armorCatchWeight = 0;
        fishConfig.spinesCatchWeight = 0;
        fishConfig.speedAdvantageCatchWeight = 0;
        fishConfig.wanderWeight = 0;
        fishConfig.wanderJitter = 0;
        fishConfig.huntRadius = 50;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] predatorGenes = GeneRegistry.STANDARD.defaults();
        predatorGenes[GeneRegistry.DIET_POSITION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 1.5f;
        predatorGenes[GeneRegistry.JAW_STRENGTH_INDEX] = 1f;
        predatorGenes[GeneRegistry.BODY_LENGTH_INDEX] = 2f;
        // aggression defaults to 0.7 (Milestone 15), not 1 — this test isolates the brain's own
        // attackGateThreshold and wants a guaranteed attempt whenever that gate allows it.
        predatorGenes[GeneRegistry.AGGRESSION_INDEX] = 1f;

        float[] preyGenes = GeneRegistry.STANDARD.defaults();
        preyGenes[GeneRegistry.BODY_LENGTH_INDEX] = 0.4f;
        preyGenes[GeneRegistry.ARMOR_INDEX] = 0f;
        preyGenes[GeneRegistry.SPINES_INDEX] = 0f;
        preyGenes[GeneRegistry.TOXICITY_INDEX] = 0f;

        FishPopulation fish = new FishPopulation(4);
        int predator = fish.spawn(100, 100, 10.0, new Genome(predatorGenes));
        int prey = fish.spawn(101, 100, 10.0, new Genome(preyGenes));
        fish.setBrain(predator, predatorBrain);
        fish.setBrain(prey, stationaryBrain(brainConfig.hiddenLayerSize)); // isolate the attack gate from the prey's own (otherwise lazily-random) movement

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, brainConfig, new Rng(1), 1.0 / 30.0, 1);
        return fish.count();
    }

    @Test
    void mateReadinessGateBlocksAnOtherwiseCertainMatingWhenTheBrainSaysNo() {
        BrainConfig brainConfig = new BrainConfig();
        brainConfig.mode = BrainConfig.Mode.NEURAL;

        // Thrust (output 1) held at -1 too, so both fish stay put for the whole run — isolates
        // the mate-readiness gate from any drift a default (zero-bias -> thrust01=0.5) brain
        // would otherwise cause.
        int countWhenBlocked = runMateScenario(brainConfig,
            multiOutputBrain(brainConfig.hiddenLayerSize, new int[]{1, 3}, new float[]{-1f, -1f}));
        int countWhenAllowed = runMateScenario(brainConfig,
            multiOutputBrain(brainConfig.hiddenLayerSize, new int[]{1, 3}, new float[]{-1f, 1f}));

        assertEquals(2, countWhenBlocked, "a brain outputting negative mate-readiness should never let its fish attempt sexual reproduction");
        assertTrue(countWhenAllowed > 2, "a brain outputting positive mate-readiness should reproduce exactly like steering mode would");
    }

    private static int runMateScenario(BrainConfig brainConfig, NeuralBrain brain) {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.growthRate = 5.0;
        algaeConfig.spreadRate = 0;
        algaeConfig.maxEnergyPerCell = 100.0;
        algaeConfig.initialFillFraction = 1.0;
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();

        FishConfig fishConfig = new FishConfig();
        fishConfig.maxAgeTicks = 1_000_000;
        fishConfig.startingEnergy = 20.0;
        fishConfig.eatRate = 10.0;
        fishConfig.digestionEfficiency = 0.9;
        fishConfig.movementCostCoefficient = 0.0001;
        fishConfig.wanderWeight = 0;
        fishConfig.wanderJitter = 0;
        fishConfig.minCarnivoryToHunt = 2.0; // isolate reproduction from predation, same reasoning as FishSystemReproductionTest
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] genesA = GeneRegistry.STANDARD.defaults();
        genesA[GeneRegistry.SEXUAL_REPRODUCTION_TENDENCY_INDEX] = 1f;
        genesA[GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX] = 15f;
        float[] genesB = genesA.clone();

        FishPopulation fish = new FishPopulation(4);
        int a = fish.spawn(100, 100, 20.0, new Genome(genesA));
        int b = fish.spawn(101, 100, 20.0, new Genome(genesB));
        fish.setBrain(a, brain);
        fish.setBrain(b, brain);

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < 200; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, brainConfig, rng, 1.0 / 30.0, t);
        }
        return fish.count();
    }

    @Test
    void hybridModeModulatesRatherThanIgnoringSteering() {
        FishConfig fishConfig = new FishConfig();
        fishConfig.maxAgeTicks = 1_000_000;
        fishConfig.wanderJitter = 0;
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.growthRate = 0;
        Environment environment = neutralEnvironment();
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        BrainConfig steeringConfig = new BrainConfig();
        BrainConfig hybridConfig = new BrainConfig();
        hybridConfig.mode = BrainConfig.Mode.HYBRID;
        NeuralBrain brain = constantOutputBrain(hybridConfig.hiddenLayerSize, 0, 1f); // hard "turn" signal

        double steeringFinalX = runTrajectory(fishConfig, algaeConfig, environment, geneticsConfig, steeringConfig, null);
        double hybridFinalX = runTrajectory(fishConfig, algaeConfig, environment, geneticsConfig, hybridConfig, brain);

        assertNotEquals(steeringFinalX, hybridFinalX, "hybrid mode's NN modulation should visibly change the trajectory steering alone would produce");
    }

    private static double runTrajectory(FishConfig fishConfig, AlgaeConfig algaeConfig, Environment environment,
                                         GeneticsConfig geneticsConfig, BrainConfig brainConfig, NeuralBrain brain) {
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        FishPopulation fish = new FishPopulation(4);
        int i = fish.spawn(100, 100, 20.0, Genome.defaults(GeneRegistry.STANDARD));
        if (brain != null) {
            fish.setBrain(i, brain);
        }
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        for (int t = 0; t < 60; t++) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, brainConfig, rng, 1.0 / 30.0, t);
        }
        return fish.x(0);
    }
}
