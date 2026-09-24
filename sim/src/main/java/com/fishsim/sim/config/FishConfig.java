package com.fishsim.sim.config;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tunables for fish movement, energy, and steering (SPEC.md §4.1, §4.3, §4.6 stage 1). Body mass
 * and metabolism rate are genome-driven as of Milestone 3 (see {@code GeneRegistry}); everything
 * else here is still uniform across all fish.
 */
public final class FishConfig {

    /** Fish spawned at world creation, placed at uniform-random positions. */
    public int initialCount = 200;

    /**
     * Gene id -> value, applied to founder fish only (not later generations, which mutate
     * normally from there). SPEC.md §4.8's "seed predators" preset — e.g. {@code configs/
     * seed-predators.json} sets {@code dietPosition}/{@code mouthSize}/{@code jawStrength} here
     * to start with carnivore-leaning founders instead of waiting for mutation to discover
     * predation on its own.
     */
    public Map<String, Float> founderGeneOverrides = new LinkedHashMap<>();

    /**
     * Hard cap on population: reproduction stops once this many fish are alive (SPEC.md §11
     * requires population "does not go extinct or explode unboundedly"). This is a blunt
     * safeguard, not emergent carrying capacity — see docs/DECISIONS.md. Matches SPEC.md §10's
     * stated real-time performance target.
     */
    public int maxPopulation = 5000;

    public double startingEnergy = 5.0;

    /** Ticks a fish can live before dying of old age. */
    public long maxAgeTicks = 30_000;

    public double maxSpeed = 60.0;
    public double maxAcceleration = 90.0;

    /** Fraction of velocity kept each tick after drag; 1 = no drag, 0 = stops instantly. */
    public double dragRetentionPerTick = 0.96;

    /** Movement cost per tick = movementCostCoefficient * speed^2 * mass (SPEC.md §4.1). */
    public double movementCostCoefficient = 0.00008;

    /** How far (world units) a newborn is placed from its parent. */
    public double reproductionScatterRadius = 10.0;

    /** How far (world units) a fish scans the algae grid for the richest nearby cell. */
    public double senseRadius = 60.0;

    /** Minimum cell energy worth bothering to seek out or eat. */
    public double eatThreshold = 1.0;

    /** Max energy a fish can strip from its current cell per tick. */
    public double eatRate = 1.0;

    /** Fraction of eaten energy actually retained; the rest is digestion loss, not created. */
    public double digestionEfficiency = 0.7;

    /** Personal-space radius for the soft fish-fish separation steering force. */
    public double separationRadius = 15.0;

    /** Spatial hash cell size for neighbor queries; should cover the largest interaction radius. */
    public double spatialCellSize = 60.0;

    /** Energy/tick per (temperature unit beyond tolerance)^2 — see optimalTemperature/temperatureTolerance genes. */
    public double temperaturePenaltyCoefficient = 0.002;

    /** Energy/tick per unit of temperatureTolerance — the gene's constant cost (SPEC.md §5.3: "lower peak efficiency"). */
    public double temperatureToleranceCostCoefficient = 0.0005;

    // --- Predation (SPEC.md §4.8, Milestone 6) ---

    /** Fish with dietPosition below this never attempt to hunt (a pure-herbivore performance/realism shortcut). */
    public double minCarnivoryToHunt = 0.1;

    /** How far (world units) a fish scans for prey to attack. */
    public double huntRadius = 40.0;

    /**
     * Performance cap (SPEC.md §10, Milestone 10): at most this many candidates from a hunt's
     * spatial-hash query are examined for detection chance, even if more are in range. Without
     * this, a densely-clustered population (SPEC.md §11's population-cap scenarios routinely
     * produce this — see docs/DECISIONS.md) makes every hunting fish's attack attempt cost
     * proportional to local density, and profiling (SPEC.md §10) showed predation dominating
     * per-tick cost by a wide margin at high population. Candidates are examined in
     * spatial-hash traversal order, not sorted by distance/detectability, so capping means a
     * hunting fish in a dense cluster might not find the single *most* detectable prey in
     * range — an accepted tradeoff, not a bug (see docs/DECISIONS.md).
     */
    public int maxHuntCandidatesPerAttempt = 24;

    /** Base per-tick chance of noticing a prey candidate, before contrast/preference/distance adjust it. */
    public double baseDetectionChance = 0.1;

    /** Detection chance added per unit of hue contrast (0..0.5) between prey and the local biome background. */
    public double contrastDetectionWeight = 1.2;

    /** Detection chance added when prey hue exactly matches the predator's preyColorPreference gene, tapering to 0 at maximum hue distance. */
    public double preferenceDetectionWeight = 0.5;

    /** Detection chance added when prey's relative mass exactly matches the predator's preySizePreference gene (SPEC.md §5.3, Milestone 17), tapering to 0 at maximum size mismatch. */
    public double preySizePreferenceDetectionWeight = 0.3;

    /** Base catch probability once a prey is detected and in range, before jaw/armor/spines/speed adjust it. */
    public double baseCatchChance = 0.5;

    public double jawStrengthCatchWeight = 0.6;
    public double armorCatchWeight = 0.6;
    public double spinesCatchWeight = 0.4;

    /** Catch-probability change per unit of (attacker speed - prey speed), world units/sim-second. */
    public double speedAdvantageCatchWeight = 0.01;

    /** Energy/tick upkeep per unit of jawStrength, whether or not this fish hunts this tick. */
    public double jawStrengthUpkeepCoefficient = 0.001;

    /** Energy/tick upkeep per unit of spines. */
    public double spinesUpkeepCoefficient = 0.001;

    /** Energy/tick upkeep per unit of toxicity. */
    public double toxicityUpkeepCoefficient = 0.003;

    /** Extra effective mass (movement-cost only, not actual body mass) added per unit of armor. */
    public double armorMassPenaltyCoefficient = 0.5;

    /** Energy damage to the attacker per unit of the eaten prey's toxicity, on a successful catch. */
    public double toxicityDamageCoefficient = 8.0;

    /** Energy value of one unit of prey body mass, on top of the prey's own stored energy, when eaten. */
    public double meatEnergyPerMass = 3.0;

    /** Energy cost charged to the attacker whenever it actually lunges at a detected target (SPEC.md §5.3 aggression: "energy spent") — win or lose. */
    public double attackAttemptEnergyCost = 0.05;

    /** Additional energy cost to the attacker specifically when the prey escapes the catchChance roll (SPEC.md §5.3 aggression: "injury risk"). */
    public double failedAttackInjuryCost = 0.3;

    /**
     * Fraction of a dead fish's (stored energy + meatEnergyPerMass*mass), minus whatever a
     * successful predator already ate, that returns to its current algae cell as detritus
     * (SPEC.md §4.2/§4.8) rather than vanishing. Applies to every death (starvation, old age,
     * predation leftovers) — see docs/DECISIONS.md for why this isn't a separate detritus food type.
     */
    public double corpseReturnFraction = 0.5;

    /**
     * Genetic distance (SPEC.md §5.2) below which an attack counts as cannibalism (no species
     * concept exists yet — Milestone 7 — so this is a proxy: "close enough in gene-space to
     * probably be the same species").
     */
    public double cannibalismGeneticDistanceThreshold = 0.08;

    /** Multiplier applied to energy gained from a cannibalistic catch (SPEC.md §4.8: "can be allowed but penalized"). */
    public double cannibalismEnergyMultiplier = 0.5;

    // --- Sexual reproduction and mate choice (SPEC.md §4.7, Milestone 7) ---

    /** How far (world units) a fish scans for a mate when attempting sexual reproduction. */
    public double mateSearchRadius = 40.0;

    /**
     * Genetic distance (SPEC.md §5.2) above which two fish are incompatible and cannot produce
     * offspring together — "what makes species real rather than just visual clusters" (SPEC.md
     * §4.7). Independent of {@code species.compatibilityThreshold}: that one governs clustering
     * for phylogeny bookkeeping, this one governs whether mating can actually happen. They're
     * usually set close together, but keeping them separate config knobs lets one be tuned
     * without silently moving the other.
     */
    public double matingCompatibilityDistanceThreshold = 0.15;

    /** Widest acceptable hue distance from matePreferenceHue, at matePreferenceStrength = 0 (totally indifferent). */
    public double matingHueToleranceMax = 0.5;

    /** Narrowest acceptable hue distance from matePreferenceHue, at matePreferenceStrength = 1 (maximally picky). */
    public double matingHueToleranceMin = 0.05;

    public double wanderWeight = 30.0;
    /**
     * Std. dev. (radians) of the per-tick random walk applied to each fish's wander heading.
     * Kept small: velocity only builds up over several ticks (see dragRetentionPerTick), so a
     * heading that re-randomizes every tick (a large value here) fights its own drag and nets
     * out to slow, jittery motion instead of a coherent swimming direction.
     */
    public double wanderJitter = 0.15;
    public double seekFoodWeight = 50.0;
    public double separationWeight = 100.0;

    // --- Schooling (SPEC.md §4.6 Stage 1, Milestone 11) — steering weights for the
    // schoolingCohesion/schoolingAlignment genes; STEERING and HYBRID modes only (NEURAL mode
    // replaces Stage 1 steering entirely, same as wander/seek-food). Gated behind non-zero genes
    // in FishSystem, so a population that hasn't evolved schooling pays no extra query cost. ---

    /** How far (world units) a fish senses same-species neighbors for schooling — separate from and typically larger than separationRadius (personal space) and senseRadius (food). */
    public double schoolingRadius = 60.0;

    public double schoolingCohesionWeight = 40.0;
    public double schoolingAlignmentWeight = 30.0;

    // --- Flee (SPEC.md §5.3 Behavior, Milestone 14) — STEERING/HYBRID only, gated behind a
    // non-zero fleeDistance gene, same pattern as schooling above. ---

    /** Steering weight for fleeing directly away from a detected threat — stronger than wanderWeight/seekFoodWeight, representing urgent evasive action. */
    public double fleeWeight = 70.0;

    // --- Preferred depth (SPEC.md §5.3 Behavior, Milestone 18) ---

    /** Constant-magnitude steering weight pulling toward preferredDepth * worldHeight — deliberately weaker than seekFoodWeight, so hunger still wins out over a depth preference. */
    public double preferredDepthWeight = 15.0;

    // --- Territoriality (SPEC.md §5.3 Behavior, Milestone 19) ---

    /** Extra repulsion strength (same units/formula as separationWeight) against same-species neighbors, scaled by the territoriality gene. */
    public double territorialPushWeight = 150.0;

    /** Energy cost charged once per tick a territoriality > 0 fish actually has a same-species neighbor within separationRadius, scaled by the gene's own value. */
    public double territorialFightEnergyCost = 0.2;

    // --- Hunting style (SPEC.md §5.3 Behavior, Milestone 20) ---

    /** Steering weight for pursuing the nearest catchable candidate within huntRadius, scaled by the huntingStyle gene. */
    public double huntingPursuitWeight = 40.0;

    // --- Activity cycle (SPEC.md §5.3 Behavior, Milestone 21) ---

    /** Energy tax per tick per unit of mismatch between activityCycle and the current light level at this fish's position. */
    public double activityCycleCostCoefficient = 0.05;

    // --- Parental care (SPEC.md §5.3 Behavior, Milestone 22) ---

    /** Extra starting energy per offspring, on top of eggEnergy, scaled by the parentalCare gene. */
    public double parentalCareEnergyBonusPerOffspring = 3.0;

    /** One-time energy cost paid by the parent per reproduction event (not per offspring), scaled by the parentalCare gene. */
    public double parentalCareGuardingCost = 1.0;

    // --- Color discrimination (SPEC.md §5.3 Senses, Milestone 23) ---

    /** Energy tax per tick per unit of colorDiscrimination above its neutral default of 1.0. */
    public double colorDiscriminationCostCoefficient = 0.1;

    // --- Lateral line sensitivity (SPEC.md §5.3 Senses, Milestone 24) ---

    /** World units of extra flee-detection radius per unit of lateralLineSensitivity, added onto fleeDistance. */
    public double lateralLineRadiusBonus = 60.0;

    /** Energy/tick upkeep per unit of lateralLineSensitivity, whether or not it detects anything this tick. */
    public double lateralLineUpkeepCoefficient = 0.002;

    // --- Field of view (SPEC.md §5.3 Senses, Milestone 25) ---

    /** Detection-range bonus a narrower fieldOfView receives, at fieldOfView=0: effectiveRadius = baseRadius * (1 + this * (1 - fieldOfView)). */
    public double fieldOfViewAcuityBonus = 0.5;

    // --- Growth rate (SPEC.md §5.3 Physiology, Milestone 26) ---

    /** Ticks a fish spends "growing" (paying growthCostCoefficient) before growthRate's tax fades to 0. 0 disables the mechanic entirely (default — this simulation has no actual size-over-time growth model to pair it with; see GeneRegistry). */
    public long growthDurationTicks = 0;

    /** Energy/tick tax at age 0, fading linearly to 0 as a fish finishes its (growthDurationTicks / growthRate) growth period. No-op while growthDurationTicks is 0. */
    public double growthCostCoefficient = 0.05;

    // --- Maturity age (SPEC.md §5.3 Reproduction, Milestone 12) ---

    /** The maturityAge gene's permanent metabolic tax = maturityAgeCostCoefficient / (maturityAge + maturityAgeCostFloor). */
    public double maturityAgeCostCoefficient = 0.05;

    /** Floor added to maturityAge before dividing, so a gene value of 0 (the default) doesn't divide by zero. */
    public double maturityAgeCostFloor = 50.0;

    // --- Vision range (SPEC.md §5.3 Senses, Milestone 13) ---

    /** Energy tax per tick per unit of visionRange above its neutral default of 1.0 (see GeneRegistry). */
    public double visionRangeCostCoefficient = 0.15;

    // --- Fat storage capacity (SPEC.md §5.3 Physiology, Milestone 16) ---

    /** Baseline energy cap before the fatStorageCapacity gene's multiplier — set far above anything a fish plausibly accumulates, so the cap is a no-op at the gene's default. */
    public double baseFatStorageCapacity = 1000.0;

    /** Energy tax per tick per unit of fatStorageCapacity above its neutral default of 1.0 (see GeneRegistry). */
    public double fatStorageCostCoefficient = 0.1;

    public void validate() {
        requireNonNegative("fish.initialCount", initialCount);
        requirePositive("fish.maxPopulation", maxPopulation);
        requireNonNegative("fish.startingEnergy", startingEnergy);
        requirePositive("fish.maxAgeTicks", maxAgeTicks);
        requirePositive("fish.maxSpeed", maxSpeed);
        requirePositive("fish.maxAcceleration", maxAcceleration);
        requireRange01("fish.dragRetentionPerTick", dragRetentionPerTick);
        requireNonNegative("fish.movementCostCoefficient", movementCostCoefficient);
        requireNonNegative("fish.reproductionScatterRadius", reproductionScatterRadius);
        requirePositive("fish.senseRadius", senseRadius);
        requireNonNegative("fish.eatThreshold", eatThreshold);
        requireNonNegative("fish.eatRate", eatRate);
        requireRange01("fish.digestionEfficiency", digestionEfficiency);
        requirePositive("fish.separationRadius", separationRadius);
        requirePositive("fish.spatialCellSize", spatialCellSize);
        requireNonNegative("fish.temperaturePenaltyCoefficient", temperaturePenaltyCoefficient);
        requireNonNegative("fish.temperatureToleranceCostCoefficient", temperatureToleranceCostCoefficient);
        requireRange01("fish.minCarnivoryToHunt", minCarnivoryToHunt);
        requirePositive("fish.huntRadius", huntRadius);
        requirePositive("fish.maxHuntCandidatesPerAttempt", maxHuntCandidatesPerAttempt);
        requireNonNegative("fish.baseDetectionChance", baseDetectionChance);
        requireNonNegative("fish.contrastDetectionWeight", contrastDetectionWeight);
        requireNonNegative("fish.preferenceDetectionWeight", preferenceDetectionWeight);
        requireNonNegative("fish.preySizePreferenceDetectionWeight", preySizePreferenceDetectionWeight);
        requireNonNegative("fish.preferredDepthWeight", preferredDepthWeight);
        requireNonNegative("fish.territorialPushWeight", territorialPushWeight);
        requireNonNegative("fish.territorialFightEnergyCost", territorialFightEnergyCost);
        requireNonNegative("fish.huntingPursuitWeight", huntingPursuitWeight);
        requireNonNegative("fish.activityCycleCostCoefficient", activityCycleCostCoefficient);
        requireNonNegative("fish.parentalCareEnergyBonusPerOffspring", parentalCareEnergyBonusPerOffspring);
        requireNonNegative("fish.parentalCareGuardingCost", parentalCareGuardingCost);
        requireNonNegative("fish.colorDiscriminationCostCoefficient", colorDiscriminationCostCoefficient);
        requireNonNegative("fish.lateralLineRadiusBonus", lateralLineRadiusBonus);
        requireNonNegative("fish.lateralLineUpkeepCoefficient", lateralLineUpkeepCoefficient);
        requireNonNegative("fish.fieldOfViewAcuityBonus", fieldOfViewAcuityBonus);
        requireNonNegative("fish.growthDurationTicks", growthDurationTicks);
        requireNonNegative("fish.growthCostCoefficient", growthCostCoefficient);
        requireNonNegative("fish.baseCatchChance", baseCatchChance);
        requireNonNegative("fish.jawStrengthCatchWeight", jawStrengthCatchWeight);
        requireNonNegative("fish.armorCatchWeight", armorCatchWeight);
        requireNonNegative("fish.spinesCatchWeight", spinesCatchWeight);
        requireNonNegative("fish.speedAdvantageCatchWeight", speedAdvantageCatchWeight);
        requireNonNegative("fish.jawStrengthUpkeepCoefficient", jawStrengthUpkeepCoefficient);
        requireNonNegative("fish.spinesUpkeepCoefficient", spinesUpkeepCoefficient);
        requireNonNegative("fish.toxicityUpkeepCoefficient", toxicityUpkeepCoefficient);
        requireNonNegative("fish.armorMassPenaltyCoefficient", armorMassPenaltyCoefficient);
        requireNonNegative("fish.toxicityDamageCoefficient", toxicityDamageCoefficient);
        requireNonNegative("fish.meatEnergyPerMass", meatEnergyPerMass);
        requireNonNegative("fish.attackAttemptEnergyCost", attackAttemptEnergyCost);
        requireNonNegative("fish.failedAttackInjuryCost", failedAttackInjuryCost);
        requireRange01("fish.corpseReturnFraction", corpseReturnFraction);
        requireNonNegative("fish.cannibalismGeneticDistanceThreshold", cannibalismGeneticDistanceThreshold);
        requireRange01("fish.cannibalismEnergyMultiplier", cannibalismEnergyMultiplier);
        requirePositive("fish.mateSearchRadius", mateSearchRadius);
        requireNonNegative("fish.matingCompatibilityDistanceThreshold", matingCompatibilityDistanceThreshold);
        requireNonNegative("fish.matingHueToleranceMin", matingHueToleranceMin);
        if (matingHueToleranceMax < matingHueToleranceMin) {
            throw new IllegalArgumentException("fish.matingHueToleranceMax must be >= matingHueToleranceMin");
        }
        requireNonNegative("fish.wanderWeight", wanderWeight);
        requireNonNegative("fish.wanderJitter", wanderJitter);
        requireNonNegative("fish.seekFoodWeight", seekFoodWeight);
        requireNonNegative("fish.separationWeight", separationWeight);
        requirePositive("fish.schoolingRadius", schoolingRadius);
        requireNonNegative("fish.schoolingCohesionWeight", schoolingCohesionWeight);
        requireNonNegative("fish.schoolingAlignmentWeight", schoolingAlignmentWeight);
        requireNonNegative("fish.fleeWeight", fleeWeight);
        requireNonNegative("fish.maturityAgeCostCoefficient", maturityAgeCostCoefficient);
        requirePositive("fish.maturityAgeCostFloor", maturityAgeCostFloor);
        requireNonNegative("fish.visionRangeCostCoefficient", visionRangeCostCoefficient);
        requirePositive("fish.baseFatStorageCapacity", baseFatStorageCapacity);
        requireNonNegative("fish.fatStorageCostCoefficient", fatStorageCostCoefficient);
    }

    private static void requirePositive(String name, double value) {
        if (!(value > 0)) {
            throw new IllegalArgumentException(name + " must be positive, was " + value);
        }
    }

    private static void requireNonNegative(String name, double value) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must not be negative, was " + value);
        }
    }

    private static void requireRange01(String name, double value) {
        if (value < 0 || value > 1) {
            throw new IllegalArgumentException(name + " must be within [0, 1], was " + value);
        }
    }
}
