package com.fishsim.sim.brain;

import com.fishsim.sim.config.BrainConfig;
import com.fishsim.sim.rng.Rng;

/**
 * A small fixed-topology feedforward network whose weights are genes (SPEC.md §4.6 Stage 2):
 * {@link #INPUT_COUNT} inputs -> one hidden layer ({@code hiddenCount}, fixed per run by {@code
 * BrainConfig.hiddenLayerSize} — NEAT-style topology evolution is explicitly "a possible later
 * extension," not this milestone) -> {@link #OUTPUT_COUNT} outputs, tanh activation throughout so
 * every output is bounded to [-1, 1] regardless of weight magnitude.
 *
 * Weights are a flat {@code float[]}, not registry {@code GeneDef}s — SPEC.md §5.1: "genes
 * controlling neural weights ... live in a separate variable-length section of the genome," not
 * the fixed, named {@code GeneRegistry}. They therefore don't factor into {@code GeneticDistance}
 * or species clustering (see docs/DECISIONS.md for that tradeoff).
 *
 * Layout of the weight array (length {@link #weightCount(int)}):
 * <pre>
 * [0, INPUT_COUNT*hidden)                       input -> hidden weights, row-major by hidden unit
 * [INPUT_COUNT*hidden, +hidden)                 hidden biases
 * [+hidden*OUTPUT_COUNT)                        hidden -> output weights, row-major by output unit
 * [+OUTPUT_COUNT)                                output biases
 * </pre>
 */
public final class NeuralBrain {

    /** food, threat, prey, mate, same-species neighbor (dx,dy each) + energy + temperature + light + depth + age + oscillator. */
    public static final int INPUT_COUNT = 16;

    /** turn, thrust, attack/eat gate, mate readiness, schooling urge (SPEC.md §4.6 Stage 2 suggested outputs). */
    public static final int OUTPUT_COUNT = 5;

    private final int hiddenCount;
    private final float[] weights;

    public NeuralBrain(int hiddenCount, float[] weights) {
        int expected = weightCount(hiddenCount);
        if (weights.length != expected) {
            throw new IllegalArgumentException(
                "expected " + expected + " weights for hiddenCount=" + hiddenCount + ", got " + weights.length);
        }
        this.hiddenCount = hiddenCount;
        this.weights = weights;
    }

    public static int weightCount(int hiddenCount) {
        return INPUT_COUNT * hiddenCount + hiddenCount + hiddenCount * OUTPUT_COUNT + OUTPUT_COUNT;
    }

    public static NeuralBrain random(int hiddenCount, float initRange, Rng rng) {
        float[] w = new float[weightCount(hiddenCount)];
        for (int i = 0; i < w.length; i++) {
            w[i] = (float) rng.nextDouble(-initRange, initRange);
        }
        return new NeuralBrain(hiddenCount, w);
    }

    /** @param inputs must have length {@link #INPUT_COUNT}. @return a fresh array of length {@link #OUTPUT_COUNT}, each in [-1, 1]. */
    public float[] evaluate(float[] inputs) {
        int hiddenBiasOffset = INPUT_COUNT * hiddenCount;
        int hiddenToOutputOffset = hiddenBiasOffset + hiddenCount;
        int outputBiasOffset = hiddenToOutputOffset + hiddenCount * OUTPUT_COUNT;

        float[] hidden = new float[hiddenCount];
        for (int h = 0; h < hiddenCount; h++) {
            float sum = weights[hiddenBiasOffset + h];
            int rowBase = h * INPUT_COUNT;
            for (int i = 0; i < INPUT_COUNT; i++) {
                sum += inputs[i] * weights[rowBase + i];
            }
            hidden[h] = (float) Math.tanh(sum);
        }

        float[] outputs = new float[OUTPUT_COUNT];
        for (int o = 0; o < OUTPUT_COUNT; o++) {
            float sum = weights[outputBiasOffset + o];
            int rowBase = hiddenToOutputOffset + o * hiddenCount;
            for (int h = 0; h < hiddenCount; h++) {
                sum += hidden[h] * weights[rowBase + h];
            }
            outputs[o] = (float) Math.tanh(sum);
        }
        return outputs;
    }

    /**
     * Clone + mutate, mirroring {@code Genome.mutate}: each weight independently has {@code
     * weightMutationRate} chance to mutate by Gaussian noise scaled by {@code weightMutationScale}
     * (rarely, a much larger multiple), then clamped to {@code [-weightClampRange,
     * weightClampRange]}. Unlike a registry gene, a weight has no biologically meaningful range —
     * the clamp is pure numerical hygiene against unbounded drift over many generations, not a
     * modeled constraint.
     */
    public NeuralBrain mutate(BrainConfig config, Rng rng) {
        float[] child = weights.clone();
        for (int i = 0; i < child.length; i++) {
            if (rng.nextDouble() >= config.weightMutationRate) {
                continue;
            }
            double scale = config.weightMutationScale;
            if (rng.nextDouble() < config.rareMutationChance) {
                scale *= config.rareMutationScaleMultiplier;
            }
            float delta = (float) (rng.nextGaussian() * scale);
            child[i] = clamp(child[i] + delta, config.weightClampRange);
        }
        return new NeuralBrain(hiddenCount, child);
    }

    /** Blended crossover, mirroring {@code Genome.crossoverWith} — independent random blend weight per NN weight. Both brains must share {@code hiddenCount} (fixed topology per run). */
    public NeuralBrain crossoverWith(NeuralBrain other, Rng rng) {
        if (other.hiddenCount != hiddenCount) {
            throw new IllegalArgumentException("cannot cross brains with different hiddenCount: " + hiddenCount + " vs " + other.hiddenCount);
        }
        float[] child = new float[weights.length];
        for (int i = 0; i < child.length; i++) {
            float w = (float) rng.nextDouble();
            child[i] = weights[i] * w + other.weights[i] * (1 - w);
        }
        return new NeuralBrain(hiddenCount, child);
    }

    private static float clamp(float value, float range) {
        return Math.max(-range, Math.min(range, value));
    }

    public int hiddenCount() {
        return hiddenCount;
    }
}
