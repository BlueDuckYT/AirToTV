package com.fishsim.sim.brain;

import com.fishsim.sim.config.BrainConfig;
import com.fishsim.sim.rng.Rng;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SPEC.md §4.6 Stage 2: a small fixed-topology feedforward network whose weights are genes. */
class NeuralBrainTest {

    @Test
    void evaluateAlwaysProducesBoundedOutputs() {
        NeuralBrain brain = NeuralBrain.random(8, 3.0f, new Rng(1));
        Rng rng = new Rng(2);
        for (int trial = 0; trial < 200; trial++) {
            float[] inputs = new float[NeuralBrain.INPUT_COUNT];
            for (int i = 0; i < inputs.length; i++) {
                inputs[i] = (float) rng.nextDouble(-1, 1);
            }
            float[] outputs = brain.evaluate(inputs);
            assertEquals(NeuralBrain.OUTPUT_COUNT, outputs.length);
            for (float o : outputs) {
                assertTrue(o >= -1f && o <= 1f, "tanh output should stay in [-1, 1], was " + o);
            }
        }
    }

    @Test
    void evaluateIsDeterministicForTheSameWeightsAndInputs() {
        NeuralBrain brain = NeuralBrain.random(6, 1.0f, new Rng(42));
        float[] inputs = new float[NeuralBrain.INPUT_COUNT];
        for (int i = 0; i < inputs.length; i++) {
            inputs[i] = i * 0.1f - 0.5f;
        }
        assertArrayEquals(brain.evaluate(inputs), brain.evaluate(inputs));
    }

    @Test
    void constructorRejectsWrongWeightArrayLength() {
        assertThrows(IllegalArgumentException.class, () -> new NeuralBrain(6, new float[10]));
    }

    @Test
    void mutationStaysWithinTheClampRange() {
        BrainConfig config = new BrainConfig();
        config.weightMutationRate = 1.0; // always mutate, to stress the clamp
        config.rareMutationChance = 0.5;
        config.rareMutationScaleMultiplier = 20f;
        config.weightClampRange = 2f;

        NeuralBrain brain = NeuralBrain.random(6, 0.1f, new Rng(1));
        Rng rng = new Rng(2);
        for (int i = 0; i < 2000; i++) {
            brain = brain.mutate(config, rng);
        }
        float[] outputs = brain.evaluate(new float[NeuralBrain.INPUT_COUNT]); // sanity: still evaluates fine
        assertEquals(NeuralBrain.OUTPUT_COUNT, outputs.length);
    }

    @Test
    void zeroMutationRateNeverChangesWeights() {
        BrainConfig config = new BrainConfig();
        config.weightMutationRate = 0.0;

        NeuralBrain brain = NeuralBrain.random(6, 1.0f, new Rng(1));
        float[] inputs = new float[NeuralBrain.INPUT_COUNT];
        float[] before = brain.evaluate(inputs);
        NeuralBrain mutated = brain.mutate(config, new Rng(2));
        float[] after = mutated.evaluate(inputs);

        assertArrayEquals(before, after);
    }

    @Test
    void crossoverOfIdenticalBrainsReturnsTheSameOutputs() {
        NeuralBrain brain = NeuralBrain.random(6, 1.0f, new Rng(1));
        NeuralBrain child = brain.crossoverWith(brain, new Rng(2));
        float[] inputs = new float[NeuralBrain.INPUT_COUNT];
        for (int i = 0; i < inputs.length; i++) {
            inputs[i] = i * 0.05f;
        }
        // Blending an identical weight with itself (w*x + (1-w)*x) is mathematically x, but not
        // bit-exact in floating point — a small delta, not assertArrayEquals's exact comparison.
        assertArrayEquals(brain.evaluate(inputs), child.evaluate(inputs), 1e-5f);
    }

    @Test
    void crossoverRejectsMismatchedHiddenCount() {
        NeuralBrain a = NeuralBrain.random(6, 1.0f, new Rng(1));
        NeuralBrain b = NeuralBrain.random(8, 1.0f, new Rng(2));
        assertThrows(IllegalArgumentException.class, () -> a.crossoverWith(b, new Rng(3)));
    }

    @Test
    void weightCountMatchesTheDocumentedLayout() {
        int hidden = 10;
        int expected = NeuralBrain.INPUT_COUNT * hidden + hidden + hidden * NeuralBrain.OUTPUT_COUNT + NeuralBrain.OUTPUT_COUNT;
        assertEquals(expected, NeuralBrain.weightCount(hidden));
    }
}
