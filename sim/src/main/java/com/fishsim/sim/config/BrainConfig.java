package com.fishsim.sim.config;

/**
 * Tunables for the optional neural-brain behavior mode (SPEC.md §4.6 Stage 2). {@code mode}
 * defaults to {@link Mode#STEERING} — the pre-Milestone-9 gene-weighted steering behavior,
 * completely unchanged — so every existing config and test keeps its exact prior behavior unless
 * it explicitly opts in.
 */
public final class BrainConfig {

    /** SPEC.md §4.6: "The config should allow choosing steering, neural, or hybrid (steering with NN modulation)." */
    public enum Mode {
        STEERING, NEURAL, HYBRID
    }

    public Mode mode = Mode.STEERING;

    /** Fixed per run (no NEAT-style topology evolution yet — SPEC.md §4.6 calls that a later extension). */
    public int hiddenLayerSize = 12;

    /** Founder brain weights are drawn uniformly from [-weightInitRange, weightInitRange]. */
    public float weightInitRange = 1.0f;

    /** Per-weight mutation probability on reproduction, same pattern as {@code GeneticsConfig.mutationRate}. */
    public double weightMutationRate = 0.1;

    /** Std. dev. of the Gaussian noise added to a mutating weight. */
    public float weightMutationScale = 0.3f;

    public double rareMutationChance = 0.01;
    public float rareMutationScaleMultiplier = 5f;

    /** Numerical hygiene, not a modeled biological constraint — see {@code NeuralBrain.mutate}. */
    public float weightClampRange = 4f;

    /** How far (world units) a brain-enabled fish senses food/threat/prey/mate/same-species-neighbor for its inputs. */
    public double senseRadius = 80.0;

    /** Radians the "turn" output can redirect a fish's heading in one tick, at full deflection. */
    public float maxTurnRadiansPerTick = 0.3f;

    /** The "attack/eat" output must exceed this for a brain-enabled fish to attempt a hunt this tick. */
    public float attackGateThreshold = 0f;

    /** The "mate readiness" output must exceed this for a brain-enabled fish to attempt sexual mate-seeking this tick. */
    public float mateGateThreshold = 0f;

    /** Steering weight for the schooling-cohesion force (pull toward nearby same-species neighbors), scaled by the "schooling urge" output. Neural-mode-only — Stage 1 steering has no cohesion force (see docs/DECISIONS.md). */
    public double schoolingCohesionWeight = 40.0;

    /** Ticks per full cycle of the internal-oscillator input (SPEC.md §4.6: "an internal oscillator"). */
    public long oscillatorPeriodTicks = 300;

    public void validate() {
        if (hiddenLayerSize <= 0) {
            throw new IllegalArgumentException("brain.hiddenLayerSize must be positive, was " + hiddenLayerSize);
        }
        if (weightInitRange <= 0) {
            throw new IllegalArgumentException("brain.weightInitRange must be positive, was " + weightInitRange);
        }
        if (weightMutationRate < 0 || weightMutationRate > 1) {
            throw new IllegalArgumentException("brain.weightMutationRate must be within [0, 1], was " + weightMutationRate);
        }
        if (weightMutationScale < 0) {
            throw new IllegalArgumentException("brain.weightMutationScale must not be negative, was " + weightMutationScale);
        }
        if (rareMutationChance < 0 || rareMutationChance > 1) {
            throw new IllegalArgumentException("brain.rareMutationChance must be within [0, 1], was " + rareMutationChance);
        }
        if (rareMutationScaleMultiplier < 0) {
            throw new IllegalArgumentException("brain.rareMutationScaleMultiplier must not be negative, was " + rareMutationScaleMultiplier);
        }
        if (weightClampRange <= 0) {
            throw new IllegalArgumentException("brain.weightClampRange must be positive, was " + weightClampRange);
        }
        if (senseRadius <= 0) {
            throw new IllegalArgumentException("brain.senseRadius must be positive, was " + senseRadius);
        }
        if (maxTurnRadiansPerTick < 0) {
            throw new IllegalArgumentException("brain.maxTurnRadiansPerTick must not be negative, was " + maxTurnRadiansPerTick);
        }
        if (schoolingCohesionWeight < 0) {
            throw new IllegalArgumentException("brain.schoolingCohesionWeight must not be negative, was " + schoolingCohesionWeight);
        }
        if (oscillatorPeriodTicks <= 0) {
            throw new IllegalArgumentException("brain.oscillatorPeriodTicks must be positive, was " + oscillatorPeriodTicks);
        }
    }
}
